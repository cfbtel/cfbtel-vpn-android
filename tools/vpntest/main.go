// SPDX-License-Identifier: MIT
//
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

// vpntest is the test office for the Android emulator check (GitHub Actions): a WireGuard peer in user space
// with a web page (http://10.99.0.1/) and a DNS relay inside the tunnel. It writes the phone's WireGuard
// configuration to -conf, waits until -done exists (or -hold runs out), then reports what it saw from the phone.
//
//	vpntest -conf /tmp/office.conf -endpoint 10.0.2.2:51820 [-port 51820] [-hold 10m]
//
// Exit code 0 = the phone made a handshake, loaded the page and resolved names through the tunnel.
package main

import (
	"crypto/rand"
	"encoding/base64"
	"encoding/hex"
	"flag"
	"fmt"
	"io"
	"log"
	"net"
	"net/http"
	"net/netip"
	"os"
	"slices"
	"strings"
	"sync/atomic"
	"time"

	"golang.org/x/crypto/curve25519"
	"golang.zx2c4.com/wireguard/conn"
	"golang.zx2c4.com/wireguard/device"
	"golang.zx2c4.com/wireguard/tun/netstack"
)

const page = "CFBTEL VPN test OK"

var (
	peerAddr   = netip.MustParseAddr("10.99.0.1")
	clientAddr = netip.MustParsePrefix("10.99.0.2/32")
	pageHits   atomic.Int64
	dnsQueries atomic.Int64
)

type key [32]byte

func newKey() (priv, pub key) {
	if _, err := rand.Read(priv[:]); err != nil {
		log.Fatal(err)
	}
	priv[0] &= 248
	priv[31] = (priv[31] & 127) | 64
	p, err := curve25519.X25519(priv[:], curve25519.Basepoint)
	if err != nil {
		log.Fatal(err)
	}
	copy(pub[:], p)
	return
}

func (k key) b64() string { return base64.StdEncoding.EncodeToString(k[:]) }
func (k key) hex() string { return hex.EncodeToString(k[:]) }

func main() {
	confPath := flag.String("conf", "/tmp/office.conf", "write the phone's WireGuard configuration here")
	endpoint := flag.String("endpoint", "10.0.2.2:51820", "this test office as the phone reaches it (10.0.2.2 = the computer running the emulator)")
	port := flag.Int("port", 51820, "UDP port to listen on")
	done := flag.String("done", "/tmp/vpntest.done", "stop when this file exists")
	hold := flag.Duration("hold", 10*time.Minute, "stop after this long at most")
	flag.Parse()

	serverPriv, serverPub := newKey()
	clientPriv, clientPub := newKey()

	tdev, tnet, err := netstack.CreateNetTUN([]netip.Addr{peerAddr}, nil, 1420)
	if err != nil {
		log.Fatalf("test office: %v", err)
	}
	dev := device.NewDevice(tdev, conn.NewDefaultBind(), device.NewLogger(device.LogLevelError, "[test office] "))
	cfg := fmt.Sprintf("private_key=%s\nlisten_port=%d\npublic_key=%s\nallowed_ip=%s\n", serverPriv.hex(), *port, clientPub.hex(), clientAddr)
	if err := dev.IpcSet(cfg); err != nil {
		log.Fatalf("test office: %v", err)
	}
	if err := dev.Up(); err != nil {
		log.Fatalf("test office: %v", err)
	}

	ln, err := tnet.ListenTCP(&net.TCPAddr{IP: peerAddr.AsSlice(), Port: 80})
	if err != nil {
		log.Fatalf("test office web page: %v", err)
	}
	go http.Serve(ln, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		pageHits.Add(1)
		io.WriteString(w, page)
	}))

	// DNS inside the tunnel: relay each query to a public resolver.
	uc, err := tnet.ListenUDP(&net.UDPAddr{IP: peerAddr.AsSlice(), Port: 53})
	if err != nil {
		log.Fatalf("test office DNS: %v", err)
	}
	go func() {
		buf := make([]byte, 4096)
		for {
			n, from, err := uc.ReadFrom(buf)
			if err != nil {
				return
			}
			q := slices.Clone(buf[:n])
			dnsQueries.Add(1)
			go func() {
				up, err := net.Dial("udp", "1.1.1.1:53")
				if err != nil {
					return
				}
				defer up.Close()
				up.SetDeadline(time.Now().Add(5 * time.Second))
				if _, err := up.Write(q); err != nil {
					return
				}
				ans := make([]byte, 4096)
				if m, err := up.Read(ans); err == nil {
					uc.WriteTo(ans[:m], from)
				}
			}()
		}
	}()

	conf := fmt.Sprintf("[Interface]\nPrivateKey = %s\nAddress = %s\nDNS = %s\nMTU = 1420\n\n[Peer]\nPublicKey = %s\nAllowedIPs = 0.0.0.0/0\nEndpoint = %s\nPersistentKeepalive = 25\n",
		clientPriv.b64(), clientAddr, peerAddr, serverPub.b64(), *endpoint)
	if err := os.WriteFile(*confPath, []byte(conf), 0o600); err != nil {
		log.Fatal(err)
	}
	os.Remove(*done)
	fmt.Printf("test office listening on UDP %d; phone config in %s\n", *port, *confPath)

	end := time.Now().Add(*hold)
	for time.Now().Before(end) {
		if _, err := os.Stat(*done); err == nil {
			break
		}
		time.Sleep(time.Second)
	}

	st, _ := dev.IpcGet()
	handshake, rx, tx := "0", "0", "0"
	for _, l := range strings.Split(st, "\n") {
		k, v, _ := strings.Cut(l, "=")
		switch k {
		case "last_handshake_time_sec":
			handshake = v
		case "rx_bytes":
			rx = v
		case "tx_bytes":
			tx = v
		}
	}
	failed := false
	check := func(ok bool, f string, a ...any) {
		if ok {
			fmt.Printf("PASS  "+f+"\n", a...)
		} else {
			failed = true
			fmt.Printf("FAIL  "+f+"\n", a...)
		}
	}
	check(handshake != "0", "the phone made a WireGuard handshake (last at %s)", handshake)
	check(rx != "0", "traffic from the phone reached the office (%s bytes in, %s bytes out)", rx, tx)
	check(pageHits.Load() > 0, "the phone loaded the office web page through the tunnel (%d times)", pageHits.Load())
	check(dnsQueries.Load() > 0, "the phone resolved names through the office DNS (%d queries)", dnsQueries.Load())
	dev.Close()
	if failed {
		os.Exit(1)
	}
}
