<!-- Keep a Changelog guide -> https://keepachangelog.com -->

# Flocon Intellij Network Inspector Changelog

## [Unreleased]

## [0.5.0] - 2026-12-10

### Added

- A copy button on every request and response header row copies the header as `name: value`
- Image requests are marked in the call list and details, and a type filter (HTTP, GraphQL, gRPC, Images) lets you hide or isolate them; the choice is remembered per project
- Image calls show their image in the call details, with its dimensions, file size and format; Open in browser, Copy URL, Copy image, Save and (when the Images plugin is enabled) Open full size in the IDE image editor are available. The IDE downloads the image itself, with the call's request headers
- Downloaded images are cached, on disk unless history persistence is off, with their own maximum size and age and a Clear image cache button in Settings > Tools > Network Inspector. Dimensions, size and format are remembered with the call, and the call list shows a thumbnail for every image you have opened

### Changed

- The network history database layout changed (image columns), so the history stored by earlier versions is recreated empty once when you update

## [0.4.0] - 2026-11-16

### Changed

- **Breaking:** the plugin now targets Flocon 2.0.0, which only accepts encrypted connections (`wss://` and `https://` with a self-signed certificate) and renames its protocol messages. Apps must use Flocon SDK 2.x; apps on SDK 1.x can no longer connect, and nothing in the IDE shows why

## [0.3.0] - 2026-11-10

### Added

- Network history is now saved to an embedded database in the IDE system directory and survives IDE and app restarts. Bodies are stored in full as plain text, with no truncation
- A new launch of the app keeps the previous app session's calls; the list shows the current session of the selected device and app
- Warning banner when the history database cannot be opened and history is kept in memory only
- Request and response bodies are read from the history database only when the body tab that shows them is opened, so selecting a call stays fast for very large bodies. A body whose call was purged shows a clear message
- "Clear history" (formerly "Clear All") hides the calls of the current app session of the selected device and app. Other sessions, devices and apps keep their calls, the cleared state survives an IDE restart, and nothing is deleted until retention purges it
- Network history retention: history stays under a maximum database size (default 1 GB) and a maximum age (default 7 days), evicting the oldest calls and their bodies first
- New **Settings → Tools → Network Inspector** page with three options: persist network history, maximum database size and maximum age. With persistence off, history is memory-only and nothing is written to the database
- GraphQL calls can jump to their operation in the project: "Go to GraphQL Declaration" in the call details' GraphQL section and in the call list's context menu. It scans `.graphql`, `.gql` and `.graphqls` files without needing the GraphQL plugin, waits for indexing, offers a chooser when several files match (operations of the call's type first), and offers Find in Files when none do. When the call's operation type is unknown, the matched file's keyword is shown as its type

### Changed

- The old memory limits (stored call count, body cache size, body size cap, compression toggle) are removed from the settings; they now apply only to the memory-only fallback
- GraphQL persisted-query calls no longer show "mutation" as their operation type; it now shows "Unknown" because the query text is not available
- Opening a large body no longer freezes the IDE, and the loading indicator animates (and shows for at least 250 ms) while the editor is built. JSON bodies are now pretty-printed in the background with kotlinx.serialization instead of the IDE formatter, so indentation is a fixed 4 spaces and ignores the IDE code style (other types still use the IDE formatter). Invalid JSON, and non-JSON bodies over 200,000 characters, are shown unformatted
- UI Improvements to the device/app selection menu
- Internal: device/app picker, server controls and warning banner are now shared tool window components, ready for new feature tabs
- Internal: process executor keeps double-quoted arguments with spaces intact, and a device-targeted ADB use case refuses to run when the device serial is unknown

## [0.2.3] - 2026-10-28

### Changed

- Update Flocon to 1.10.0

## [0.2.2] - 2026-05-13

### Fixed

- Fixed logic for normalizing line separators

## [0.2.1] - 2026-05-13

### Changed

- Gracefully handle binary request/response bodies.
- Updated Flocon version to [1.8.1](https://github.com/openflocon/Flocon/releases/tag/1.8.1). This will prevent the creation of the ~/Desktop/Flocon directory.

## [0.2.0] - 2026-04-28

### Changed

- Add "Show hidden tabs" button for tool window tabs.
- Redesigned the call details UI.
- UI Rewrite using Compose

### Fixed

- Fixed icon size for "View" -> "Tool Windows" menu
- Fix plugin instructions to use the correct tool window name

## [0.1.9] - 2026-03-02

### Changed

- Updated Flocon verion to [1.7.8](https://github.com/openflocon/Flocon/releases/tag/1.7.8).  This addresses issues parsing `operationName` from graphQl query params.

## [0.1.8] - 2026-02-23

### Fixed

- Fix environment variable logic
- Workaround for GraphQl mutation operationName resolution

## [0.1.7] - 2026-02-17

### Fixed

- Message service is no longer recreated with each project.
- Fix icon coloring

### Changed

- Network details panel now opens as a new tab in the network tool window.
- Move icons to left side of network list window.
- Removed storage settings.

### Added

- Columns in the network list are now togglable.
- Ability to open network details as an editor window (configurable in settings)
- A changelog :)

[Unreleased]: https://github.com/setheclark/flocon-intellij/compare/v0.5.0...HEAD
[0.5.0]: https://github.com/setheclark/flocon-intellij/compare/v0.4.0...v0.5.0
[0.4.0]: https://github.com/setheclark/flocon-intellij/compare/v0.3.0...v0.4.0
[0.3.0]: https://github.com/setheclark/flocon-intellij/compare/v0.2.3...v0.3.0
[0.2.3]: https://github.com/setheclark/flocon-intellij/compare/v0.2.2...v0.2.3
[0.2.2]: https://github.com/setheclark/flocon-intellij/compare/v0.2.1...v0.2.2
[0.2.1]: https://github.com/setheclark/flocon-intellij/compare/v0.2.0...v0.2.1
[0.2.0]: https://github.com/setheclark/flocon-intellij/compare/v0.1.9...v0.2.0
[0.1.9]: https://github.com/setheclark/flocon-intellij/compare/v0.1.8...v0.1.9
[0.1.8]: https://github.com/setheclark/flocon-intellij/compare/v0.1.7...v0.1.8
[0.1.7]: https://github.com/setheclark/flocon-intellij/commits/v0.1.7
