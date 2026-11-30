# Claude Persist for Android

Your [Claude Persist](https://github.com/jagajaga/claude-persist) chats on your phone.

Claude Code runs on your server. It keeps working when your phone locks, loses
signal, or is switched off. The app shows where each chat is, lets you answer
it, and tells you when it needs you. It is built for bad networks: it opens on
what it last saw, and a message you send offline goes out once you are back.

<p>
  <img src="docs/screenshots/01-chats.png" width="260" alt="The list of chats">
  <img src="docs/screenshots/02-chat.png" width="260" alt="A chat, with the tools Claude used and its reply">
  <img src="docs/screenshots/03-tasks.png" width="260" alt="A chat's task board">
</p>
<p>
  <img src="docs/screenshots/04-task.png" width="260" alt="An open task, with its stages and what is working on it">
  <img src="docs/screenshots/05-agent.png" width="260" alt="One agent, and everything it is doing">
  <img src="docs/screenshots/06-feed.png" width="260" alt="The feed: new messages from every chat">
</p>

## What it does

- **Chats.** Every chat on your server, with the one you are in as a tab you
  can swipe between. Messages, Claude's thinking, each tool it uses (edits are
  shown as diffs), pictures and videos. Answer its questions and permission
  requests, stop it, attach photos and files, start a new chat or fork one.
- **Task board.** For a chat with a lot going on, a second view instead of the
  scrolling chat. It shows the main agent's note, each task and its stages,
  and the decisions waiting on you. What is marked as running is what really
  is: agents, background commands, and the main agent itself. Tap a task for
  its stages and everything working on it, and tap an agent to see everything
  it does as it does it. The main agent's replies appear above where you type.
- **Feed.** The newest messages from all your chats in one place.
- **Files.** Browse the server and read files, with source code coloured the
  way VS Code colours it.
- **Server.** CPU, memory, disk and the busiest processes, with a way to stop
  a runaway one.
- **Settings for each chat.** Model, effort, how freely it may use tools, and
  which Claude account it runs on. When one account reaches its limit, only the
  chats on it move to another.
- **Notifications.** When Claude needs you, and when a chat finishes. Through
  Google's push service, so no connection is kept open in the background.
- **Updates.** The app offers its own new versions from this repository's
  releases.

## Install

1. Download the newest `claude-persist-*.apk` from
   [Releases](https://github.com/jagajaga/claude-persist-android/releases) and
   open it on your phone. Each new version installs over the last one.
2. On the server, install the
   [Claude Persist extension](https://github.com/jagajaga/claude-persist) in
   code-server and switch on its mobile gateway:

   ```bash
   echo '{"port": 7790}' > ~/.claude-persist/gateway.json   # then restart the daemon
   ```

3. In the app, enter your code-server address and sign in on its login page.

The gateway listens only on the server itself. The phone reaches it through
code-server's own proxy (`https://<your-code-server>/proxy/7790/`), so it is
behind the same login as code-server, and nothing new is opened to the
internet. The app has no server of its own: it talks only to the address you
give it.

## Build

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
