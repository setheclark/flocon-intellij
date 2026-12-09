# Flocon IntelliJ Plugin

<div align="center">
    <img alt="Icon" src="plugin/src/main/resources/META-INF/pluginIcon.svg" width="150" />
</div>


[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](https://opensource.org/licenses/MIT)
[![IntelliJ Platform](https://img.shields.io/badge/IntelliJ-2026.2%2B-blue.svg)](https://plugins.jetbrains.com/docs/intellij)

<!-- Plugin description -->
IntelliJ IDEA plugin for real-time network inspection of Android applications using the [Flocon SDK](https://github.com/openflocon/Flocon).
<!-- Plugin description end -->

---

## Features

- **Real-time Network Monitoring**: View HTTP/HTTPS requests and responses as they happen
- **Detailed Request/Response View**: Inspect headers, query parameters, request/response bodies
- **Multi-Device Support**: Monitor multiple connected Android devices simultaneously
- **Search and Filter**: Quickly find specific network calls by URL, method, headers, or request/response body
- **Persistent History**: Calls and their full bodies survive IDE and app restarts
- **Image Requests**: See the images your app loads, with their dimensions and size, and hide or isolate them with the type filter

---

## Screenshots

### Network Timeline
View all network calls in real-time with comprehensive details including method, URL, status, duration, and size.

![Network Timeline](docs/screenshots/network_timeline.png)

### Call Details
Inspect detailed request and response information including headers, query parameters, and formatted body content.

![Call Details](docs/screenshots/call_details.png)

---

## Requirements

### Plugin Requirements
- **IntelliJ IDEA**: 2026.2 or later (Community or Ultimate Edition), or Android Studio of the same platform version. Image previews need the `intellij.libraries.coil` module, which these IDEs ship
- **JDK**: 21 or later

### Android App Requirements
- **Flocon SDK 2.x**: Integrated in your Android app ([see installation](https://github.com/openflocon/Flocon)). SDK 1.x apps cannot connect, because Flocon 2.0 only accepts encrypted connections
- **ADB**: For device communication (usually installed with Android SDK)

---

## Installation

### From JetBrains Marketplace

1. Open IntelliJ IDEA
2. Go to **Settings → Plugins → Marketplace**
3. Search for **"Flocon Network Inspector"**
4. Click **Install** and restart IntelliJ IDEA

Alternatively, install directly from the [JetBrains Marketplace](https://plugins.jetbrains.com/plugin/30172-flocon-network-inspector).

### From Source

1. Clone the repository with submodules:
   ```bash
   git clone --recursive https://github.com/setheclark/flocon-intellij.git
   cd flocon-intellij
   ```

2. Build the plugin:
   ```bash
   ./gradlew buildPlugin
   ```

3. Install in IntelliJ IDEA:
   - Open IntelliJ IDEA
   - **Settings → Plugins → ⚙️ (gear icon) → Install Plugin from Disk**
   - Select: `plugin/build/distributions/flocon-intellij-<version>.zip`
   - Restart IntelliJ IDEA

---

## Usage

### 1. Set Up Your Android App

Add the Flocon SDK to your Android app. See the [Flocon documentation](https://github.com/openflocon/Flocon) for installation instructions.

### 2. Connect Your Android Device

Connect your Android device via ADB:

```bash
# Verify device is connected
adb devices

# Should show your device:
# List of devices attached
# ABC123XYZ    device
```

### 3. Open the Plugin

1. Open IntelliJ IDEA
2. **View → Tool Windows → Network Inspector**
3. The plugin will automatically:
   - Start the WebSocket server (port 8787)
   - Detect connected ADB devices
   - Begin monitoring network traffic

### 4. Run Your App

Run your Android app on the connected device. Network calls will appear in the plugin in real-time.

### 5. Inspect Network Calls

- **Click on a network call** to view detailed request/response information
- **Use the search bar** to filter calls by URL or method
- **Select a device** from the dropdown to filter by device/app
- **Toggle auto-scroll** to control automatic scrolling to new calls
- **Click "Clear All"** to delete all stored network calls, for every device, app and app session

---

## Plugin Features

### Network Call List

- **Time**: When the request was made
- **Method**: HTTP method (GET, POST, PUT, DELETE, etc.)
- **URL**: Full request URL
- **Status**: HTTP status code (200, 404, 500, etc.)
- **Duration**: Request duration in milliseconds
- **Size**: Response size in bytes

### Detail Panel

When you select a network call, the detail panel shows:

#### Overview Tab
- Request method and URL
- Response status code and message
- Request and response timestamps
- Duration
- Response size
- Query parameters (if any)

#### Request Tab
- Request headers
- Request body (formatted JSON, XML, or raw text)
- Content type

#### Response Tab
- Response headers
- Response body (formatted JSON, XML, or raw text)
- Content type
- Compression status

### Toolbar Actions

- **🔄 Start/Stop Server**: Control the WebSocket server
- **🗑️ Clear All**: Delete all stored network calls
- **📜 Auto-scroll**: Toggle automatic scrolling to new calls (enabled by default)

### Filter Panel

- **Device Selector**: Choose which device/app to monitor
- **Search**: Filter calls by URL, method, or other text
- **Type filter**: Show or hide HTTP, GraphQL, gRPC and image calls. The choice is remembered per project

---

### Image Requests

The Flocon SDK marks a response as an image when its content type starts with `image/`, or when your app says so with the `isImage` option of the OkHttp or Ktor integration. It never sends the image itself, so the IDE downloads the URL when you select the call.

- **In the list**: An image call has an image icon in the Name column. Once you have opened its image, the list shows the image itself as a thumbnail. The list never downloads anything: a call you have not opened keeps its icon.
- **In the details**: The image replaces the body pane. The left panel has an Image section with the dimensions, the file size and the format. They are remembered with the call, also after the cache dropped the image.
- **Toolbar**: Open full size (in the IDE's image editor, when the Images plugin is enabled), Copy image and Save, and a **More** menu with Open in browser and Copy URL.
- **Formats**: PNG, JPEG, WebP and GIF (shown as a still image). An image the IDE cannot decode, such as an SVG, shows an error with a Retry button.
- **The IDE requests the URL again**: The server sees one more request for each image you open, from your machine. The call's request headers are replayed, except the transport ones (`Host`, `Connection`, `Content-Length`, `Transfer-Encoding`, `Accept-Encoding`), and the method is always `GET`. `Authorization` and `Cookie` are only sent to the host of the original URL, also after a redirect. The IDE's proxy and certificate settings apply. Signed or expired URLs, and hosts only the device can reach, may fail to load; the preview then shows the status or the error.
- **Where images are cached**: Next to the history database, in the IDE system directory (`io.github.setheclark.flocon_plugin/image-cache`). Images are stored as downloaded, unredacted. A cached image is served whatever its cache headers say. With persistence off they are only kept in memory.
- **Retention**: The cache stays within a maximum size (default 256 MB, the least recently used images go first) and a maximum age (default 7 days, counted from the download and checked the first time an image is loaded after the IDE starts). **Clear history** does not remove cached images.
- **Settings**: The **Image cache** group in **Settings → Tools → Network Inspector** has the maximum size, the maximum age and a **Clear image cache** button. Both limits apply after the IDE restarts, and follow the persistence checkbox.

---

## Configuration

### ADB Configuration

The plugin auto-detects ADB from:
1. `ANDROID_HOME` environment variable
2. Common Android SDK installation paths
3. System PATH

If ADB is not detected, you'll see a warning banner with instructions.

### Network History

Network calls and their full request and response bodies are stored in an embedded SQLite database, so they survive IDE and app restarts. Bodies are stored as plain text and are never truncated.

- **App sessions**: Each launch of your app is its own session. The list shows the current session of the selected device and app. Calls from earlier launches are kept in the database, not deleted when the app starts again.
- **Where it lives**: In the IDE system directory, in a subdirectory named after the plugin id (`io.github.setheclark.flocon_plugin/network-history.db`). The system directory is per IDE and version, so two IDEs never share a database file. See [IDE directories](https://www.jetbrains.com/help/idea/directories-used-by-the-ide-to-store-settings-caches-plugins-and-logs.html) for where your IDE keeps its system directory.
- **It is a cache**: The history is lost on an IDE major upgrade, after **File → Invalidate Caches**, and when the IDE cleans up leftover directories. A plugin update that changes the database layout also starts a fresh database.
- **Stored unredacted**: Headers and bodies are written to disk exactly as the device sent them, including tokens and personal data. Treat the database file as sensitive.
- **If the database cannot be opened**: The plugin deletes and recreates it once. If that fails too, it keeps history in memory only (the latest 1000 calls, bodies truncated at 1 MB) and shows a warning banner that history will not survive a restart.
- **Retention**: History stays within a maximum database size (default 1 GB) and a maximum age (default 7 days). The oldest calls and their bodies are removed first, when the plugin starts, when you change a limit and every ten minutes. Calls you hid with **Clear history** are removed this way too.
- **Settings**: **Settings → Tools → Network Inspector** has three history options: persist network history, maximum database size and maximum age (the image cache has its own group, see [Image Requests](#image-requests)). Turning persistence off keeps history in memory only (the latest 1000 calls, bodies truncated at 1 MB) and writes nothing to the database. Persistence applies after the IDE restarts; the limits apply immediately.

---

## Troubleshooting

### Plugin doesn't show network calls

1. **Verify Flocon SDK is installed** in your Android app
2. **Check ADB connection**: Run `adb devices` to verify device is connected
3. **Check server status**: Ensure the server is running (green indicator in toolbar)
4. **Check device selection**: Verify correct device/app is selected in filter panel
5. **Check app configuration**: Ensure Flocon is configured with correct server URL

### ADB not detected

1. **Install Android SDK** if not already installed
2. **Set ANDROID_HOME** environment variable:
   ```bash
   export ANDROID_HOME=/path/to/android/sdk
   ```
3. **Add ADB to PATH**:
   ```bash
   export PATH=$PATH:$ANDROID_HOME/platform-tools
   ```

### Large responses not showing

- Bodies are stored in full, with no size cap

### Plugin crashes or freezes

1. Check IntelliJ IDEA logs: **Help → Show Log in Finder/Explorer**
2. Report issue on [GitHub Issues](https://github.com/setheclark/flocon-intellij/issues) with:
   - IntelliJ IDEA version
   - Plugin version
   - Steps to reproduce
   - Relevant log excerpts

---

## Contributing

Contributions are welcome!

Enable the pre-commit hook once per clone. It runs `ktlintFormat` and `ktlintCheck` before each commit, which CI also enforces:

```bash
git config core.hooksPath .githooks
```

Bypassing the hook with `--no-verify` is allowed, but CI will fail on ktlint violations. Run `./gradlew :core:ktlintCheck :plugin:ktlintCheck` first.

---

## License

This project is licensed under the MIT License - see the [LICENSE](LICENSE) file for details.

---

## Acknowledgments

- [Flocon SDK](https://github.com/openflocon/Flocon) - The core network inspection library

---

## Links

- **GitHub Repository**: [https://github.com/setheclark/flocon-intellij](https://github.com/setheclark/flocon-intellij)
- **Issue Tracker**: [https://github.com/setheclark/flocon-intellij/issues](https://github.com/setheclark/flocon-intellij/issues)
- **Flocon SDK**: [https://github.com/openflocon/Flocon](https://github.com/openflocon/Flocon)
