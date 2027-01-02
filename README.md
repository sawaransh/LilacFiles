<div align="center">
  <p><img src="docs/showcase/banner.svg" width="100%" alt="Lilac Files — an open source file manager for Android"></p>
  <p><strong>Android 12+</strong> · Works offline · <a href="LICENSE">MIT&nbsp;license</a></p>
  <p>
    <a href="https://github.com/sawaransh/LilacFiles/releases/latest"><img src="docs/showcase/download.svg" height="43" alt="Download APK"></a>
    <a href="https://apps.obtainium.imranr.dev/redirect.html?r=obtainium%3A%2F%2Fadd%2Fhttps%3A%2F%2Fgithub.com%2Fsawaransh%2FLilacFiles"><img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" height="43" alt="Get it on Obtainium"></a>
    <a href="docs/guide.md"><img src="docs/showcase/guide.svg" height="43" alt="User guide"></a>
    <a href="https://github.com/sawaransh/LilacFiles/issues"><img src="docs/showcase/feedback.svg" height="43" alt="Feedback"></a>
    <a href="SUPPORT.md"><img src="docs/showcase/support.svg" height="43" alt="Support"></a>
    <a href="https://discord.gg/Cpq9hnkN78"><img src="docs/showcase/discord.svg" height="43" alt="Join Discord"></a>
  </p>
  <p><a href="https://sawaransh.github.io/LilacFiles/">Official website</a> · <a href="https://discord.gg/Cpq9hnkN78">Discord</a> · <a href="docs/screenshots/README.md">Screenshots</a> · <a href="CHANGELOG.md">Release notes</a> · <a href="docs/guide.md#building-and-testing">Build</a></p>
</div>

# Lilac Files — Open-source Android file manager

**Lilac Files** is a free file manager for Android 12 and later. Browse internal storage, SD cards, USB drives and connected folders such as Termux. Manage local files offline without an account.

Open two folders side by side, drag files between them and undo a move. You can also compare similar photos, read PDFs and look inside ZIP archives.

[Download the latest Lilac Files APK](https://github.com/sawaransh/LilacFiles/releases/latest) · [Installation guide](#-install)

<a href="docs/screenshots/README.md"><img src="docs/showcase/tour.svg" width="100%" alt="Lilac Files tour showing Home, Browse, split view, photo cleanup and navigation settings. Open the full screenshot gallery."></a>

<p align="center"><a href="docs/screenshots/README.md"><strong>Browse all 16 screenshots →</strong></a></p>

## <img src="docs/showcase/organize.svg" width="28" align="top" alt=""> Everyday tools

**Find a file.** Search for `invoice ext:pdf in:download` or tag a few documents and find them together with `tag:work`. Combine file types, filter by date or minimum size and sort results independently of Browse. Give a favorite folder its own color and icon. [Tags and folders →](docs/guide.md#organize-local-files)

**Rename a whole selection.** Turn a set of camera filenames into `Holiday 001.jpg`, `Holiday 002.jpg` and so on. Preview every change, resolve conflicts and undo the last batch.

**Listen while browsing.** Follow synced lyrics, tap a line to jump to it and edit MP3 or FLAC tags. In **Player options**, adjust lyric size and alignment. [Music player guide →](docs/guide.md#music-player)

**Remove duplicate photos.** Open **Clean up → Duplicate photos**, choose folders and review identical files in groups. Keep the camera copy, protect stars and undo the last batch. [Photo cleanup →](docs/guide.md#duplicate-photos)

**Sort through a burst of photos.** Hold the shot you want to keep or mark extras by resolution, date or file size. Review the selection before moving anything to the Bin. For identical files, use [Find duplicates](docs/guide.md#find-duplicates).

**Read and unpack.** Open a PDF inside a ZIP, extract a single file or unpack the whole archive. Local PDFs remember your last page. [Reading and archives →](docs/guide.md#reading-and-archives)

**Make Browse yours.** Drag your most-used tools into place in **Settings → Navigation bars**. Pinch to resize a grid, swipe between sections and scroll up to bring back the floating bar. [Navigation settings →](docs/guide.md#customize-the-bars)

<details>
<summary><strong>More gestures and shortcuts</strong></summary>

| To do this | Try this |
| --- | --- |
| Choose where Lilac opens | Set a local or connected folder, category or library page in [Settings → General → Start page](docs/guide.md#start-page). |
| Edit or reorder a shortcut | Hold an SD card, USB drive or connected folder in the sidebar. Release to edit its name and icon, or drag to reorder it. [Shortcut guide →](docs/guide.md#shortcut-names-and-icons) |
| Choose a viewer | Open **Settings → Default apps** and tap a file type. |
| Jump through long lists | Drag the side handle. The bubble shows your position and filename. |
| Keep a transfer running | Enable **Settings → Background activity → Continue file transfers**. |
| Customize Home | Drag sections, choose tiles and preview your changes in **Settings → Home layout**. |
| Edit text | Open a UTF-8 file or choose **New → New text file**. |
| Open Locations | Tap the Lilac logo or swipe left across the Home header. |
| Select a range | Hold a file and drag across rows. Drag back to shrink the range. |
| Review photos | Swipe between images, pinch to zoom or swipe up at normal zoom for details. |
| Move files between drives | Move files between internal storage, SD cards and USB drives. Keep both drives connected to undo the move. |
| Skim a video | Drag horizontally to seek. Swipe vertically on the left for brightness or on the right for volume. |
| Create an archive | Select files and tap **More → Compress to ZIP**. |

</details>

## <img src="docs/showcase/start.svg" width="28" align="top" alt=""> Install

1. Open the [latest GitHub release](https://github.com/sawaransh/LilacFiles/releases/latest), download the APK and tap it to open the Android installer. Or add it in [Obtainium](https://apps.obtainium.imranr.dev/redirect.html?r=obtainium%3A%2F%2Fadd%2Fhttps%3A%2F%2Fgithub.com%2Fsawaransh%2FLilacFiles) to track GitHub releases automatically.
2. In Lilac Files, tap **Connect storage** and grant **All files access** to browse shared storage.
3. Open **Browse**. In landscape, use the [folder tree](docs/guide.md#landscape-browsing) to explore a drive or tap the split icon to open two independent folders. To keep a single file list, turn off both options under **Settings → Behaviour → Landscape**.

**Updates** live in **Settings → About & GitHub updates**. Prompts are on by default. Automatic downloads are optional. Android asks before installing. [How updates work →](docs/guide.md#updates)

**Using [Obtainium](https://github.com/ImranR98/Obtainium)?** Open **Add app**, paste `https://github.com/sawaransh/LilacFiles` as the source URL and tap **Add**. Leave automatic downloads off in Lilac Files if Obtainium handles your updates.

## <img src="docs/showcase/storage.svg" width="28" align="top" alt=""> Storage and backups

- **Home → Storage** lists [mounted SD cards and USB drives](docs/guide.md#sd-cards-and-usb-drives). Check used and total space, or star a drive to keep its shortcut when disconnected. You can also [pin a folder](docs/guide.md#connected-folders) from Termux or a cloud provider. Available actions depend on the provider.
- **Bin** automatically removes items after 30 days by default. Change this in **Settings → Memory & Storage**. [How Bin cleanup works →](docs/guide.md#selection-and-gestures)
- **Secure** moves files and folders into app-private storage. Unlock to view photos and videos privately or copy items back out. Secure locks when the app pauses.
- **Backups** use Android’s file picker. Choose Google Drive or another destination in **Settings → Data & Backup**. Backups are unencrypted and exclude Secure and the Bin. [Backup and restore guide →](docs/guide.md#google-drive-backup-and-import)

> [!IMPORTANT]
> Before uninstalling or clearing app data, copy out anything you need from Secure and restore items you want from the Bin. Clearing data removes private copies and the record of original paths. If you used Workspace in an older version, [recover those files first](docs/guide.md#file-operations).

## <img src="docs/showcase/code.svg" width="28" align="top" alt=""> Build

Lilac Files is a native Java app. Use Android Studio or a JDK with Android SDK 37 and Build Tools 37.0.0. The Gradle wrapper is included.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

For F-Droid packaging, see the [build instructions and dependency checks](docs/fdroid.md).

The debug APK is in `app/build/outputs/apk/debug/`. The [build guide](docs/guide.md#building-and-testing) covers filesystem tests, signing and standalone builds. Both build paths use [version.properties](version.properties).

[MIT license](LICENSE) · [Material Symbols Rounded](https://fonts.google.com/icons) under [Apache 2.0](Material-Symbols-LICENSE.txt) · [Gradle wrapper license](https://www.apache.org/licenses/LICENSE-2.0)

---

<p align="center">
  <img src="docs/icon.svg" width="44" alt=""><br>
  <strong>Made by <a href="https://github.com/sawaransh">Sawaransh Mittal</a></strong><br>
  <a href="https://github.com/sawaransh/LilacFiles/issues">Suggest a feature or report a bug</a> · <a href="SUPPORT.md">Support Lilac Files</a>
</p>
