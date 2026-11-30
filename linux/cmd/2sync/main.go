package main

import (
	"context"
	"fmt"
	"log"
	"net/http"
	"os"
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

	d, err := daemon.New(configDir)
	if err != nil {
		log.Fatalf("init 2sync daemon: %v", err)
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

	go d.Run(ctx)

	addr := d.Config().ListenAddr
	srv := &http.Server{
		Addr:    addr,
		Handler: web.New(d).Handler(),
	}

	go func() {
		<-ctx.Done()
		shutCtx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		_ = srv.Shutdown(shutCtx)
	}()

	log.Printf("2sync is running! Open http://%s in your browser.", addr)
	if err := srv.ListenAndServe(); err != nil && err != http.ErrServerClosed {
		log.Fatalf("web server: %v", err)
	}
}
