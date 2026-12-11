# SlothLink

Android app for using and monitoring [Unsloth Studio](https://github.com/unslothai/unsloth) from your phone, on your network or remotely. Unofficial: not affiliated with Unsloth AI.

Install: download the APK from [Releases](../../releases) and open it on your phone, or `adb install SlothLink-1.0.apk`.

Build: `JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" gradle assembleDebug`

## Connect from another network (pick one)

- **Unsloth's built-in tunnel**: run `unsloth studio --secure` (or Settings → API → Remote access) and paste the `https://….trycloudflare.com` URL into the app. The URL changes every restart, and streaming is turned off automatically because quick tunnels drop SSE.
- **Tailscale** (stable address, streaming works): install Tailscale on the PC and the phone, run `unsloth studio -H 0.0.0.0 -p 8888`, and use `http://<pc-tailscale-ip>:8888`.

Same Wi‑Fi: `-H 0.0.0.0` plus `http://<pc-lan-ip>:8888`. The API key comes from Studio → Settings → API and must have **full access** (inference-only keys can't read chat history).

## Synced chats

The app uses Studio's own chat history (`/api/chat/*`) and server-owned runs (`/api/inference/chat-runs`), the same endpoints Studio's web UI uses. Chats started on the desktop show up in the drawer, and the phone follows a running reply live (thinking, tool calls, text). Chats started on the phone show up in Studio, and Studio's page fills in their replies from the run log. A reply you stop from the phone shows empty in Studio's page (the phone still shows it). These endpoints are internal to Studio, not its documented API, so a Studio update can break them.

Over a `trycloudflare.com` quick tunnel, live streaming may stall; the reply then appears when the run finishes. Tailscale streams live.

Plain `http://` is only safe on your LAN or over Tailscale, which encrypts the traffic itself.
