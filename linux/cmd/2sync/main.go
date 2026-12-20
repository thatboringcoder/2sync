package main

import (
	"context"
	"fmt"
	"log"
	"net"
	"net/http"
	"os"
	"os/exec"
	"os/signal"
	"syscall"
	"time"

	"github.com/thatboringcoder/2sync/linux/internal/config"
	"github.com/thatboringcoder/2sync/linux/internal/daemon"
	"github.com/thatboringcoder/2sync/linux/internal/web"
)

func main() {
	configDir, err := config.Dir()
	if err != nil {
		log.Fatalf("config dir: %v", err)
	}

	mode := "serve"
	if len(os.Args) > 1 {
		mode = os.Args[1]
	} else if build != "dev" {
		mode = "install"
	}
	home, err := os.UserHomeDir()
	if err != nil {
		log.Fatal(err)
	}
	switch mode {
	case "install", "open":
		if mode == "install" {
			var src string
			src, err = os.Executable()
			if err == nil {
				err = install(home, src)
			}
		}
		if err == nil {
			err = openApp(configDir)
		}
		if err != nil {
			_ = exec.Command("notify-send", "Miralier", err.Error()).Run()
			log.Fatal(err)
		}
		return
	case "update":
		if err := update(home); err != nil {
			log.Fatal(err)
		}
		return
	}
	d, err := daemon.New(configDir)
	if err != nil {
		log.Fatalf("init Miralier daemon: %v", err)
	}
	defer d.Close()

	// Optional one-shot CLI mode: `2sync sync`
	if len(os.Args) > 1 && os.Args[1] == "sync" {
		if !d.Status().Authenticated {
			log.Fatalf("not signed in yet — run `2sync` and open http://%s to sign in", d.Config().ListenAddr)
		}
		results := d.SyncAllOnce(context.Background(), "")
		for _, r := range results {
			fmt.Printf("[%s] up=%d down=%d del_local=%d trash_remote=%d conflicts=%d (%s)\n",
				r.FolderID, r.Uploaded, r.Downloaded, r.DeletedLocal, r.TrashedRemote, r.Conflicts, r.Duration.Round(time.Millisecond))
		}
		return
	}

	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()

	done := make(chan struct{})
	go func() { defer close(done); d.Run(ctx) }()

	addr := d.Config().ListenAddr
	host, _, err := net.SplitHostPort(addr)
	if err != nil || !(host == "localhost" || net.ParseIP(host).IsLoopback()) {
		log.Fatal("Miralier requires a loopback address")
	}
	srv := &http.Server{
		ReadHeaderTimeout: 5 * time.Second,
		Addr:              addr,
		Handler:           web.New(d, build).Handler(),
	}

	go func() {
		<-ctx.Done()
		shutCtx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		_ = srv.Shutdown(shutCtx)
	}()

	log.Printf("Miralier is running! Open http://%s in your browser.", addr)
	if err := srv.ListenAndServe(); err != nil && err != http.ErrServerClosed {
		log.Fatalf("web server: %v", err)
	}
	<-done
}
