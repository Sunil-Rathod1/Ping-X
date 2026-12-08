# NexChat (PingX) — Real-Time Android Messaging App

NexChat is an offline-first, real-time Android chat application built with **Jetpack Compose**, **Hilt**, **Room**, **Retrofit**, and **Socket.IO**, backed by a **Node.js + TypeScript + Express + Socket.IO + MongoDB** server.

---

## Architecture & Modules

```text
MyApplication2/
├── app/                        # Application entry point, MainActivity navigation & notification deep links
├── core/
│   ├── database/               # Room database (NexChatDatabase), entities, DAOs & Hilt module
│   ├── designsystem/           # Material 3 theme, colors & typography
│   └── network/                # Retrofit API services, AuthInterceptor & SocketManager
├── feature/
│   ├── authentication/         # OTP login (LoginScreen), profile setup (SetUserNameScreen) & TokenManager
│   └── conversations/          # ChatListScreen, ChatScreen, InAppNotificationBanner, NotificationHelper & ChatRepository
└── backend/                    # Node.js / TypeScript Express + Socket.IO + MongoDB backend
```

---

## Implemented Features

- **OTP Authentication & Profile Onboarding**:
  - 10-digit mobile number login with OTP verification (`123456` for local development).
  - Automatic routing to **Enter Your Name** (`SetUserNameScreen`) for new users via `PUT /api/auth/profile`.
- **Contact Discovery**:
  - Search registered users in **New Conversation**, displaying each user's name, mobile number, and live online badge.
- **Offline-First Real-Time Messaging**:
  - Optimistic local outbox (`PENDING` 🕒) reconciled via Socket.IO `Ack` callbacks and a 3-second REST fallback so messages never get stuck or duplicated.
  - Sequential Room updates protected by a `Mutex` (`dbMutex`) and local `tempId` reconciliation.
- **Delivery & Seen Receipts**:
  - Live status progression: `PENDING` (🕒) ➔ `SENT` (✓) ➔ `DELIVERED` (✓✓) ➔ `READ` (✓✓ blue/aqua) in both the chat room and conversation list.
- **Live Typing Indicators & Presence**:
  - Displays `<User Name> is typing...` in both `ChatScreen` (header + bottom banner) and `ChatListScreen`, clearing immediately upon message arrival.
  - Real-time `Online` / `Offline` indicators via `user_online` and `user_offline` socket events.
- **Foreground & System Notifications**:
  - Android high-priority notifications (`NotificationHelper`) with `singleTop` + `onNewIntent` deep linking directly to the conversation.
  - Floating **In-App Notification Banner** (`InAppNotificationBannerHost`) when messages arrive while on the Chat List or another chat.
- **Chat UX & WhatsApp-Style Message Actions**:
  - **Quote Reply**: Swipe right on any message (or tap Reply in selection bar) to quote-reply; tap any quote inside a bubble to scroll directly to the original message.
  - **Emoji Reactions**: Long-press a message and tap any quick emoji (`❤️ 👍 😂 😮 😢 🙏`) to react in real time; tap reaction pills below a bubble to toggle.
  - **Copy, Edit, Delete & Forward**: Long-press contextual bar with **Copy** to clipboard, **Edit** (shows `"Edited"` label), **Delete** ("Delete for everyone" or "Delete for me"), and **Forward** picker sheet (`"↪ Forwarded"` label).
  - Date separator pills (`Today`, `Yesterday`, `MMM d, yyyy`), keyboard-aware auto-scroll, `ImeAction.Send`, unread count badges, and logout confirmation with clean database/socket teardown.

---

## Backend Setup (`backend/`)

### 1. Environment Variables (`backend/.env`)
```env
PORT=3000
MONGODB_URI=<your-mongodb-connection-string>
JWT_SECRET=super_secret_jwt_key_for_nexchat
JWT_EXPIRES_IN=30d
```

### 2. Build & Run
```powershell
cd backend
npm install
npm run build
npm start
```
Verify the server is running: `GET http://localhost:3000/health`

### REST Endpoints
| Method | Endpoint | Description |
|---|---|---|
| `POST` | `/api/auth/send-otp` | Send OTP / create user if new |
| `POST` | `/api/auth/verify-otp` | Verify OTP and issue JWT (`isNewUser` flag included) |
| `PUT` | `/api/auth/profile` | Update display name, about, or profile image |
| `GET` | `/api/users?q=` | Search registered users |
| `GET` | `/api/conversations` | Fetch user's conversations & mark pending `SENT` messages `DELIVERED` |
| `POST` | `/api/conversations` | Create or retrieve a 1-on-1 conversation |
| `GET` | `/api/conversations/:id/messages` | Fetch message history & mark incoming unread messages `READ` |
| `POST` | `/api/messages` | REST fallback to send a message |

---

## Android App Setup & Build

1. The app points at the hosted Render backend (`https://nexchat-backend-i6ph.onrender.com`) in:
   - `core/network/src/main/java/com/pingx/nexchat/core/network/ApiModule.kt` (`BASE_URL`)
   - `core/network/src/main/java/com/pingx/nexchat/core/network/SocketManager.kt` (`IO.socket(...)`)

   To run against a local backend instead, change both to your machine's LAN IP (e.g. `http://192.168.x.x:3000`) or `http://10.0.2.2:3000` for the emulator.
2. Build and install the debug APK:
   ```powershell
   .\gradlew :app:assembleDebug
   adb install -t -r app\build\outputs\apk\debug\app-debug.apk
   ```
   *(If switching branches or recovering from an interrupted build, run `.\gradlew clean :app:assembleDebug`.)*
