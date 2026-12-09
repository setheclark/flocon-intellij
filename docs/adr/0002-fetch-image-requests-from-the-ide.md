# Fetch image requests from the IDE, with the IDE's Coil and HTTP stack

The Flocon SDK flags a response as an image but never sends its bytes. The plugin therefore downloads the image URL itself, when the developer opens the call, replaying the call's captured request headers. It loads and caches images with Coil, as shipped inside the IDE (`intellij.libraries.coil`), over a Coil `NetworkClient` built on IntelliJ's `HttpRequests`.

## Why the IDE downloads the image

The OkHttp and Ktor interceptors send `isImage`, the URL, the headers and the byte size, and set the body to null, so the preview has nothing to show unless the IDE asks for the image again. Sending the bytes would need an SDK change, and the upstream Flocon submodule is never modified here. Asking the device to download the image (for example through `adb shell`) was not pursued: it needs a capability the SDK does not have, and the device often cannot be reached for it.

## Consequences

- **Extra traffic from the developer's machine.** Opening an image call requests a URL the app already requested, so the server sees one more request, from a different network and client. Nothing is fetched in the background or in bulk: only the selected call is downloaded, and the call list only shows images that are already cached.
- **Credentials are replayed.** The call's captured headers are sent, so private images usually load. Transport headers (`Host`, `Connection`, `Content-Length`, `Transfer-Encoding`, `Accept-Encoding`) are dropped, the method is always `GET`, and `Authorization` and `Cookie` go only to the host of the original URL, also across redirects. This is the developer's own token going to the URL their own app already called; history already stores headers unredacted. There is no setting to turn replay off.
- **Some images will not load.** Signed URLs can expire, hosts may only be reachable from the emulator, and a server may answer the IDE differently from the device. The preview shows the status or the error and a Retry button.
- **Why not Coil's own Ktor fetcher.** A spike measured what a default fetcher does on a cross-host redirect: Ktor drops `Authorization` but forwards `Cookie`. The plugin also ships its own Ktor, while the IDE's Coil uses the IDE's Ktor in another classloader, so a client built from the plugin's jars cannot be handed to Coil. `HttpRequests` has neither problem: its tuner runs again on every redirect hop, which is where credentials are dropped, and it brings the IDE's proxy, proxy authentication and trusted certificates with it.
- **A hard dependency on `intellij.libraries.coil`.** Nothing is bundled, and the plugin does not load on an IDE without that module. It is present in IntelliJ IDEA 2026.2 and Android Studio 2026.2, which is the plugin's `sinceBuild`. Jewel's own helper for IDE-aware Coil loaders needs IDE 2026.3.1, so it is not used.
- **Cached images are served whatever their cache headers say.** A custom `CacheStrategy` always answers from the cache and stores every response, because the point is to inspect what the app loaded, not to behave like a browser.
- **Images are written to disk unredacted**, in the IDE system directory next to the history database, unless history persistence is off. Then they are only kept in memory. Coil evicts only by size, so the plugin keeps a small index of download times to expire images by age.
- **Open full size needs the Images plugin.** The temporary file handed to the IDE's image editor only opens in an editor when the bundled Images plugin registers the file type, so the action is hidden without it.
- **Formats.** The preview decodes what Skia decodes (PNG, JPEG, WebP, GIF as a still image). An image that cannot be decoded, such as an SVG, shows an error instead.
