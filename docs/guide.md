# Using Lilac Files

## Navigation

Home opens by default. Swipe across the page or drag across the bottom bar to switch sections. With the default order, swipe right on Home for Locations. Only the current section displays its name by default. Browse replaces the destinations with six icons in order — **Home**, **Copy**, **New**, **Select all**, **Bin** and **More**. Tap Copy, choose files, then tap Copy again to put them on the clipboard. Without a selection, Bin opens the list of removed items. With files selected, Bin asks for confirmation before moving them there. Use Move in the top bar to transfer selected files. Tap a folder tab to switch folders. The Up arrow goes to the parent folder or returns Home from the storage root. Settings → Navigation bars lets you reorder sections, assign tools, and toggle labels and gestures. Look & Feel changes the current palette in place.

Secure stores separate app-private copies. Your original stays where it was. Unlock with your device credential to copy files back to Workspace or remove them. Secure locks on pause. Clearing data or uninstalling Lilac removes these copies.

## Customize the bars

In **Settings → Navigation bars**, open **Main navigation** or **Browse tools**. Drag the dotted handle to change the order. Switch a row off to move it to Available. Enable a replacement there. Home and Browse stay available. Browse supports one to six tools. Reset to default restores just the bar you are editing.

## Google Drive backup and import

Install Google Drive and sign in. Open **Settings → Data & Backup**. Android’s file picker lets you select the storage provider in its side menu. Select Drive and your destination account each time. Lilac keeps no Google password or account token.

- **Back up Workspace** saves a dated, unencrypted ZIP with subfolders and hidden files. It excludes Secure, the Bin, other phone storage and app settings. The backup supports up to 10,000 entries and 2 GiB uncompressed. Leave free space for a temporary ZIP. Keep the app open and check that Drive finishes syncing before deleting any local copy.
- **Restore a ZIP backup** unpacks to a new Restored Workspace folder. Existing files stay in place. A repeated restore creates a numbered folder.
- **Import files from Drive** copies selected files into Workspace. You can also use **Save a copy to…** from a file menu to export a single file.

## Updates

Choose **Settings → About & GitHub updates → Check now** to request public release metadata from GitHub. No file contents are sent. The optional launch check is disabled by default. It checks again on a subsequent launch after 24 hours. Opening the release, downloading an APK and approving installation are separate manual actions.

## Reading and archives

Open a local PDF to read it at the last viewed page. Swipe between pages at normal zoom, drag the slider or tap the page counter to jump. Pinch or double tap to zoom. Drag while zoomed to pan.

Choose **Compress to ZIP** on a file, folder or selection. Enter a name, choose the destination and tap **Create archive**. The archive opens for inspection. While browsing a ZIP, choose a file to extract it or use **Extract all** for a new folder. A PDF up to 256 MiB can be read using a temporary copy. ZIP extraction supports 10,000 entries and 2 GiB of expanded data. GZIP works with individual files.

## Installing an APK

Tap a local APK to open Android’s installation prompt. Android may ask whether to allow installation from Lilac Files. You still confirm the installation in Android. To inspect a package first, open its file menu and choose **Package details**.

## Media viewing

Images and Videos open newest first by modification time. Use the folder button to browse the corresponding folders. Tap a media tile to open it or hold to select. In the viewer, tap to hide controls, use the info button for dimensions and file details, or open the overflow menu for file operations.

Swipe between photos, double-tap or pinch to zoom, swipe up at normal zoom for details and down to return. Large images are sampled to fit a bounded memory budget. Animated formats show a still preview.

During video playback, double-tap either side to jump ten seconds. Drag horizontally to scrub, vertically on the left for window brightness, or vertically on the right for player volume. The speed button cycles through rates. Captions depend on tracks exposed by the Android player.

## Selection and gestures

In categories, recent files and Starred, hold a file to turn the floating navigation bar into selection controls. Tap the center icon to select all. Back clears selection and restores the navigation icons. In Bin the bar offers Cancel, Select all, Invert, Restore and Delete permanently.

Selection updates visible checkmarks and actions in place. Tap an icon or hold a row, then tap more rows. **Invert** flips the selection in the same panel. Back cancels selection without a folder scan. Switching list and grid layouts reuses the loaded results.

Drag a sheet down by its handle to dismiss it. Swipe between photos or PDF pages in the preview. Short transitions and gesture feedback follow Android’s animator duration setting.

## File operations

1. Open **Workspace** to try it without a storage permission. Tap **Import** to copy files selected through Android. To work directly with the phone's shared files choose **Connect phone storage**. All files access is optional and broad. Android still restricts some directories. Local file management works offline. The internet permission lets Lilac check GitHub releases when you request or enable checks.
2. In Browse, tap **+** to add a tab. Long-press a tab to clone, reorder or close tabs. Tap the folder title to enter a path. Long-press it to copy the path.
3. Tap a file name to open it. Tap the icon or hold the row to select it. Hold another row to extend the selection across a range. Select multiple items and use **More** for sequential rename, ZIP, share and invert.
4. Tap the split icon to browse two folders. Tap the inactive header to switch the active panel. Hold a file icon and drag onto a folder or panel header, then choose **Copy here** or **Move here**. Alternatively select items and use the transfer button in the destination header.
5. Open **More → Tasks & clipboard** for the clipboard, a session log and one level of undo for a move or rename. Copies get a numbered suffix on name collisions. A stopped batch keeps already completed changes. Keep the app open during transfers.
6. In **Settings → Behaviour**, choose pull-down behaviour, per-folder layout, thumbnails, haptics and other controls. Under **Look & Feel**, turn **Phone colours** on to replace the default lilac palette with your system colours. **Other storage & cloud** connects Android document providers. Import a copy for local editing, then use **Save a copy to…** to export.

**Before uninstalling or clearing data**, export files you need from Workspace and restore items from the Bin. Workspace is app-private. Lilac stores each root's bin in `.LilacBin` with original paths recorded in app preferences. Clearing data loses that mapping.

## Building and testing

Open this directory in Android Studio. Install SDK 37 and Build Tools 37.0.0. Gradle 9.4.1 and Android Gradle Plugin 9.2.1 are configured. The Gradle wrapper downloads dependencies on first use.

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

The supplied APK was built via the standalone macOS script with Android Studio's JDK 25, Google SDK tools, OpenSSL and zip. It runs the disk tests, compiles the Java sources and resources, then signs and verifies `build/Lilac-Files.apk`. It does not download any code. Adjust the SDK path if installed elsewhere.

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export ANDROID_HOME="$HOME/Library/Android/sdk"
./build.sh
```

The script looks for a private key and password file under `.signing/`. If absent it creates a new pair. Keep this directory private and back it up separately. A new key or Gradle debug key cannot update the supplied APK in place. Export Workspace files before changing signing identities.

## Code map

| Source | Responsibility |
| --- | --- |
| HomeIndex.java | Background category counts and the six most recent files |
| Main.java | Activity, appearance, local browsing, text editor, bin and operation results |
| MediaStage.java, PhotoSurface.java and Movie.java | Immersive media controls, photo paging, image decoding and video gestures |
| FileCell.java and Motion.java | Reusable file rows and tiles, selection feedback and transitions |
| Navigator.java | Tab navigation, gestures, history, panels and drag targets |
| Disk.java | Path checks, transfers and archive operations |
| Tools.java and Undo.java | Search options, hash tools, batch actions and reversal of moves or renames |
| Providers.java and Reader.java | Android storage providers, export and temporary read grants |
| Builtins.java and Tables.java | Local previews, playback, archive browsing and SQLite viewer |
| RunTest.java and DiskTest.java | Android 17 view workflows and standalone filesystem tests |

Material Symbols Rounded vectors were converted from @material-symbols/svg-400 0.51.0. Apache 2.0 licence included. The Gradle wrapper is also distributed under Apache 2.0.
