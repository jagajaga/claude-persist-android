# Claude Persist for Mac and Android

Your [Claude Persist](https://github.com/jagajaga/claude-persist) chats in a
Mac app and on your phone.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/mac-chat-dark.png">
  <img src="docs/screenshots/mac-chat-light.png" alt="The Mac app: the list of chats on the left, and a chat with the tools Claude used and its reply">
</picture>

Claude Code, Codex and Gemini run on your server. They keep working when your
laptop is shut or your phone loses signal. The apps show where each chat is,
let you answer it, and tell you when it needs you. They are built for bad
networks: they open on what they last saw, and a message you send offline goes
out once you are back.

## What they do

### Task board

For a chat with a lot going on, a second view instead of the scrolling chat. It
shows the main agent's note, each task and its stages, and the decisions
waiting on you. What is marked as running is what really is: agents, background
commands, and the main agent itself. Open a task to see everything working on
it, and an agent to watch what it does as it does it.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/mac-tasks-dark.png">
  <img src="docs/screenshots/mac-tasks-light.png" alt="A chat's task board: the main agent's note, a decision to make, and the tasks being worked on">
</picture>

### Feed

The newest messages from all your chats in one place. **Main only** hides the
subagents. Pick a chat to answer it there, or write one message to every chat
that is running.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/mac-feed-dark.png">
  <img src="docs/screenshots/mac-feed-light.png" alt="The feed: new messages from every chat, with a box to message all of them">
</picture>

### Files

Browse the server and read files, with source code coloured the way VS Code
colours it.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/mac-code-dark.png">
  <img src="docs/screenshots/mac-code-light.png" alt="A source file from the server, with coloured syntax">
</picture>

### And the rest

- **Chats.** Every chat on your server, open in tabs: messages, thinking, each
  tool used (edits are shown as diffs), pictures and videos. Answer questions
  and permission requests, stop a chat, attach photos and files, start a new
  one or fork one.
- **Claude, Codex or Gemini.** Pick one for each chat. A label shows which it
  is.
- **Settings for each chat.** Model, effort, how freely it may use tools, and
  which account it runs on. When one account reaches its limit, only the chats
  on it move to another. You can keep part of an account in reserve.
- **Server.** CPU, memory, disk and the busiest processes, with a way to stop a
  runaway one.
- **Notifications.** When a chat needs you, and when it finishes.
- **Light and dark.** Dark is VS Code's Dark (Visual Studio).
- **Updates.** Both apps offer their own new versions from this repository's
  releases.

## On your phone

<p>
  <img src="docs/screenshots/phone-chats.png" width="23%" alt="The list of chats on a phone">
  <img src="docs/screenshots/phone-chat.png" width="23%" alt="A chat on a phone">
  <img src="docs/screenshots/phone-tasks.png" width="23%" alt="A chat's task board on a phone">
  <img src="docs/screenshots/phone-feed.png" width="23%" alt="The feed on a phone">
</p>

The same app, laid out for a phone. Swipe between open chats. Notifications come
through Google's push service, so no connection is kept open in the background.

## Install

### 1. The server

Install the [Claude Persist extension](https://github.com/jagajaga/claude-persist)
in code-server and switch on its mobile gateway:

```bash
echo '{"port": 7790}' > ~/.claude-persist/gateway.json   # then restart the daemon
```

The gateway listens only on the server itself. The apps reach it through
code-server's own proxy (`https://<your-code-server>/proxy/7790/`), so it is
behind the same login as code-server, and nothing new is opened to the
internet. The apps have no server of their own: they talk only to the address
you give them.

### 2. The app

- **Mac** (Apple silicon). Download the newest `Claude-Persist-*.dmg` from
  [Releases](https://github.com/jagajaga/claude-persist-apps/releases), open it
  and drag the app to Applications. It is signed and notarized by Apple. The Mac
  app is released less often than the Android one, so its file may be a few
  releases down.
- **Android** (8.0 or newer). Download the newest `claude-persist-*.apk` from
  [Releases](https://github.com/jagajaga/claude-persist-apps/releases) and open
  it on your phone. Each new version installs over the last one.

Then enter your code-server address in the app and sign in on its login page.

## Build

Both apps are one Kotlin codebase: `shared/` holds the screens and the logic,
`app/` the Android app and `desktop/` the Mac app.

### Android

You need JDK 17, Gradle 8.11 or newer, and the Android SDK (`ANDROID_HOME`)
with its licences accepted. The Android Gradle plugin downloads the platform
it builds against.

```bash
gradle assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
gradle testDebugUnitTest      # unit tests
```

Notifications through Google need Firebase settings in
`app/google-services.json` (or the `GOOGLE_SERVICES_JSON` variable). The file is
never committed. A build without it works the same, and keeps a background
connection for notifications instead.

Every push to `main` builds a signed APK and publishes it as a release.

### Mac

On a Mac, with the same JDK, Gradle and Android SDK (Gradle sets up the Android
modules too):

```bash
MAC_VERSION=1.0.0 scripts/build-mac.sh   # dist/Claude-Persist-1.0.0.dmg
gradle :desktop:test                     # unit tests
```

Set `APPLE_TEAM_ID` to sign the app with your Developer ID and have Apple
notarize it. Without it the app runs on the Mac that built it, and elsewhere only
after "Open Anyway".
