<div align="center">
  <img src="docs/icon.svg" width="90" alt="">
  <h1>Lilac Files</h1>
  <p>A native Android file manager with folder tabs, split view and built-in media playback.</p>
  <p><strong>Android 12+</strong> · Offline file management · Optional GitHub update checks</p>
  <p>
    <a href="https://github.com/sawaransh/LilacFiles/releases/latest"><strong>Download the latest APK</strong></a>
    &nbsp; · &nbsp; <a href="docs/guide.md">User guide</a>
    &nbsp; · &nbsp; <a href="CHANGELOG.md">Release notes</a>
    &nbsp; · &nbsp; <a href="SUPPORT.md">Support Lilac Files</a>
  </p>
</div>

| Home | Browse | Split view |
| :---: | :---: | :---: |
| ![Home with storage, file categories and recent documents](docs/screenshots/home.png) | ![Internal storage in dark mode with the seven Browse actions](docs/screenshots/browse.png) | ![Documents and Download open in separate panels](docs/screenshots/split.png) |

## Organize your files

| Batch rename | Tags | Folder styles |
| :---: | :---: | :---: |
| ![Preview two numbered filenames](docs/screenshots/rename.png) | ![Tag a document for work](docs/screenshots/tags.png) | ![Preview a folder color and icon](docs/screenshots/folder.png) |

Select several files and open **More → Batch rename**. Preview every change before you apply it. Add a tag like **Work** and search for `tag:work` to find related files across folders. [See how to organize files](docs/guide.md#organize-local-files).

## Read, organize and back up

| PDF reader | Navigation editor | Google Drive |
| :---: | :---: | :---: |
| ![PDF with page scrubber, zoom and rotation](docs/screenshots/reader.png) | ![Drag handles and Browse tool switches](docs/screenshots/navigation.png) | ![Folder backup, restore and import options](docs/screenshots/backup.png) |

- [**Search by name and folder**](docs/guide.md#search-and-storage-cleaner) with queries like `invoice ext:pdf in:download`. Tap **Clean up** on Home to review large files and similar photos.
- [**Connect a folder**](docs/guide.md#connected-folders) to pin it to Home, preview images and browse subfolders. Available actions depend on your storage provider.
- **Compare similar photos** while scanning continues. Hold a keeper or mark extras across groups by resolution, date or size. Review the selection before moving photos to the Bin.
- **Pinch to resize** file and gallery grids. Follow batch deletion progress in the top banner.
- [**Find duplicates**](docs/guide.md#find-duplicates) by content, compare folders and dates, then review extra copies before moving them to the Bin.
- **Read a PDF** from a folder or inside a ZIP. Drag the page slider or tap the page number. Local documents remember where you stopped.
- **Create a ZIP** from a selection, choose the destination and browse the result. Extract one file or unpack the archive into a new folder.
- **Back up a folder** from Settings → Data & Backup. Choose Google Drive in Android’s picker. Restore to a separate folder or import individual files. Backups are unencrypted and exclude Secure and Bin.
- **Manage updates** in Settings → About & GitHub updates. See what changed in your installed version, control daily prompts and opt into automatic APK downloads. Android asks before installing.

## Try it in a minute

1. Install the APK from [Releases](https://github.com/sawaransh/LilacFiles/releases/latest). Tap **Connect storage** and grant Android’s All files access to browse shared folders.
2. Open **Browse** and choose **More → New tab**. Tap a tab to switch folders or use split view to see two at once. Swiping across the list changes app sections.
3. Hold a file icon and drag it to the other panel’s header. Choose **Copy here** or **Move here**. Open **More** to undo the last move.

## Everyday shortcuts

| To do this | Try this |
| --- | --- |
| Open Locations | Swipe left across the Home header or tap the lilac flower. |
| Show the floating bar | Scroll back up. The bar stays within reach during selection. |
| Select a range | Hold a file and drag across rows or tiles. Drag back to shrink the range. Use **Select all** in the bottom bar for the whole folder. |
| Organize a batch | Select several files and open **More** to rename them, apply tags or create a ZIP. |
| Review photos | Swipe between images, pinch to zoom or swipe up at normal zoom for details. |
| Skim a video | Drag horizontally to scrub. Swipe vertically on the left for brightness or on the right for volume. |
| Make the controls yours | Open **Settings → Navigation bars** to drag rows, switch tools on or off and change labels or gestures. |

<details>
<summary><strong>More screenshots</strong> · Grid, dark mode and settings</summary>

| Folder tabs | Dark mode | Settings |
| :---: | :---: | :---: |
| ![Internal storage in grid view with two tabs](docs/screenshots/lightgrid.png) | ![Home with the dark lavender palette](docs/screenshots/night.png) | ![Settings with navigation and appearance options](docs/screenshots/settings.png) |

</details>

## Installing APKs

Tap a local APK to open the Android installer. Android may request permission to install apps from this source. For version information and declared permissions, choose **Package details** in the file menu.

## Where your files live

Browse works directly in shared phone storage. Select files, tap **Copy** or **Move**, then pick a destination. Cancelling keeps your selection.

**Secure** saves a separate copy behind the device credential. The original stays in place. Secure locks when the app pauses.

> [!IMPORTANT]
> Before uninstalling or clearing app data, copy anything you need out of Secure, recover any older private files from **Settings → Data & Backup** and restore any Bin items you want to keep. Clearing data removes private copies and the Bin’s record of original paths.

## Build and test

Use Android Studio or a JDK with Android SDK 37 and Build Tools 37.0.0. The project includes the Gradle wrapper.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

The debug APK is in `app/build/outputs/apk/debug/`. The [build guide](docs/guide.md#building-and-testing) covers the standalone signed build, filesystem tests and signing keys. Both build paths read [version.properties](version.properties).

## Credits

[Material Symbols Rounded](https://fonts.google.com/icons) vectors are distributed under the [Apache 2.0 license](Material-Symbols-LICENSE.txt). The Gradle wrapper is distributed under [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0).
