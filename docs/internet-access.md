# Reaching the server from anywhere (Cloudflare Tunnel)

The server stays on the home computer and is never opened to the internet directly. A small program, `cloudflared`,
runs on the same computer and makes an outgoing connection to Cloudflare. Cloudflare then passes requests for
`https://photos.alexgu.net` through that connection to the server on `127.0.0.1:8080`. No router settings are changed.

The server's password is the protection, so set one first (`npm run set-password` in `server/`). Wrong passwords are
limited to 5 per 10 minutes per visitor (the visitor's real address comes from Cloudflare's `CF-Connecting-IP` header).

## What was set up (2026-10-27, on the laptop)

1. Downloaded `cloudflared.exe` from Cloudflare's GitHub releases into `%USERPROFILE%\cloudflared-tool\` (outside the repo).
2. `cloudflared tunnel login` (opens the browser; choose the domain `alexgu.net` and click Authorize). This leaves
   `cert.pem` in `%USERPROFILE%\.cloudflared\`.
3. `cloudflared tunnel create alex-photos` makes the tunnel and a credentials file `<tunnel-id>.json` in the same folder.
4. `cloudflared tunnel route dns alex-photos photos.alexgu.net` adds the DNS record.
5. `%USERPROFILE%\.cloudflared\config.yml`:

```yaml
tunnel: <tunnel-id>
credentials-file: %USERPROFILE%\.cloudflared\<tunnel-id>.json

ingress:
  - hostname: photos.alexgu.net
    service: http://127.0.0.1:8080
  - service: http_status:404
```

6. `cloudflared tunnel run alex-photos` keeps the tunnel up. It must be running for the address to work.

Nothing in `%USERPROFILE%\.cloudflared\` belongs in git: the `.json` file and `cert.pem` are secrets.

## Checking it

- `https://photos.alexgu.net/api/health` answers `{"ok":true,"authRequired":true}`.
- `https://photos.alexgu.net/api/items` without a login answers 401.
- In the app: Settings (the gear), address `https://photos.alexgu.net`, Connect, log in.

## The website

The server also serves a website from `server/web/`, at the same address: open `https://photos.alexgu.net` in any
browser and log in with the server password. It shows the library (Years, Months, Days, All, Albums), opens pictures
and videos full size, and can download them. A login cookie keeps the browser logged in; Log out ends it. When the
server is updated, the whole `server` folder (including `web`) must be copied over.

## Moving it to the desktop (the home server computer)

1. Install `cloudflared` there (same download as above) and copy `config.yml` and `<tunnel-id>.json` into that
   computer's `%USERPROFILE%\.cloudflared\` with a USB drive. Fix the `credentials-file` path in `config.yml`.
2. Start the server (`server\start-server.cmd`), then `cloudflared tunnel run alex-photos`.
3. Make both start by themselves after a reboot, then reboot once and check the health address above.
4. Stop the tunnel on the laptop so only one computer runs it.

## Things to know

- Cloudflare's free-plan terms restrict serving lots of video or large files through its CDN. Whether Tunnel traffic
  counts is unclear; personal use at this size is probably fine. If the account were ever limited, a private WireGuard
  tunnel is the fallback.
- A request body through Cloudflare's free plan is limited to 100 MB; the app sends 8 MB pieces, so uploads are fine.
- Tailscale was not used: Alex chose against it after the "Tailworm" report of 2026-10-25.
