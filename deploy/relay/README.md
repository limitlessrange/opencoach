# The OpenCoach push relay

Apple takes notifications for the app only from whoever holds the project's key. A server someone runs at home can't have
that key, so its notifications go through this relay at `https://push.opencoach.nl` (ADR 0050).

**You don't need this folder to run OpenCoach.** A server uses the project's relay by itself, and
`OPENCOACH_PUSH_RELAY=off` in `backend.env` turns that off. Only the project, and somebody who builds the app under their
own Apple team, runs a relay.

```
OpenCoach server --https--> Cloudflare tunnel --> relay (this folder) --> Apple --> the phone, which decrypts
```

The text is encrypted on the sending server and only the phone has the key. The relay sees that a notification passes, the
sending server's address and the phone's address at Apple. It has no database and writes nothing to disk; its log holds
counts and warnings, never a phone's address or a server's.

## Setting it up, once

1. **Image.** CI publishes `opencoach-push-relay:edge` at night when `main` is green. A new ghcr package starts private: on GitHub,
   *Packages* › `opencoach-push-relay` › *Package settings* › *Change visibility* › *Public*.
   Not needed when the machine is logged in to ghcr with an account that may read it.
2. **Apple's key**, in the Apple developer account: *Certificates, Identifiers & Profiles* › *Keys* › *+*, Apple Push
   Notifications service, environment *Production*, *Topic Specific* with `com.limitlessrange.opencoach`. The `.p8` file can be downloaded once: keep it in the
   password manager, next to its key id.
3. **On the server,** in a folder of its own with `compose.yml` and `relay.env.example` from here:
   ```bash
   cp relay.env.example relay.env && chmod 600 relay.env      # then fill in the key id and the team id
   sudo install -o 10001 -g 10001 -m 400 <the downloaded .p8> apns-key.p8
   docker compose --env-file relay.env up -d
   docker compose --env-file relay.env ps                     # "healthy" after half a minute
   docker logs opencoach-relay-relay-1                        # "push relay listening on ..., Apple at https://api.push.apple.com"
   ```
   Then delete the downloaded file. The key goes nowhere else: not into git, a chat, a cloud folder or a backup that leaves the house unencrypted.
4. **Tunnel.** `push.opencoach.nl` to port 30245 of this machine, as `opencoach.nl` (site/README.md "Deploy"). The port
   listens on this machine only; when the tunnel runs on another machine, set `RELAY_LISTEN` to this machine's LAN address. Never open it on the router and
   never put another proxy with a log in between: the path holds the phone's address at Apple.
5. **Cloudflare.** Servers call this address, not browsers: no "Under Attack" mode, bot challenge or cache rule for this
   host, or every notification fails. No Logpush for it either.
6. **Check from outside:** `curl -s -o /dev/null -w '%{http_code}\n' https://push.opencoach.nl/health` prints 200. Whether Apple takes the key shows
   without a phone: a push for a made-up token answers 503, and a minute later the log counts `apple-400-BadDeviceToken` (good) or a 403 (the key, key id or team id is wrong).
   Then turn notifications on in the app: the page says "Meldingen staan aan in deze app" only after Apple took the test.

## Day to day

| | |
|---|---|
| Update | `pull` and `up -d`, or the server's nightly updater. While it restarts, notifications wait for the server's next try |
| Roll back | `RELAY_TAG=<commit sha>` in `relay.env`, `up -d` |
| New key | make a second one at Apple, replace `apns-key.p8` and the key id, `up -d`, then revoke the old one |
| Key leaked | revoke it at Apple at once (notifications stop, nothing else does), then a new key |
| Stop it | `docker compose --env-file relay.env down`: phones get nothing, servers keep working |

A `WARN` in the log means one of three things: Apple refuses the relay's own settings (key, team or app), a limit is full, or
Apple does not answer. One line a minute per kind at most.
