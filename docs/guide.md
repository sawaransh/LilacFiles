# Using Lilac Files

## Navigation

Home opens by default. **Internal storage** shows used, free and total space. Tap it to browse the device. Swipe across the page or drag across the bottom bar to switch sections. Swipe left across the Home header or tap the Lilac logo to open Locations. With the default order, swiping right on Home also opens Locations. In **Settings → Navigation bars**, turn off **Floating navigation bar** to dock the bar at the bottom. The fixed bar stays visible while you scroll. The floating bar is the default and slides away as you scroll down and returns when you reverse direction. It stays visible during selection. Only the current section displays its name by default. The capsule follows your swipe into Browse. Shared icons slide into place as the other tools appear. Browse shows seven icons in order — **Home**, **Copy**, **Search**, **New**, **Select all**, **More** and **Bin**. Tap Copy, choose files, then tap Copy again to choose a destination and confirm with **Copy here**. Without a selection, Bin opens the list of removed items. With files selected, Bin asks for confirmation before moving them there. Use Move in the top bar to transfer selected files. Tap a folder tab to switch folders. The Up arrow goes to the parent folder or returns Home from the storage root. Settings → Navigation bars lets you reorder sections, assign tools, and toggle labels and gestures. Look & Feel changes the current palette in place.

With **All files access**, windows at least 600 dp wide show a Home panel beside your files. Tap the panel’s top arrow to switch between labels and icons. Lilac saves your choice. On short landscape screens, open **More → Manage tabs** to switch folder tabs. In landscape windows at least 840 dp wide, Browse can open two folders side by side automatically. Use the split icon to switch back to one folder.

**Secure** moves items out of shared storage. Select files or folders and drag them onto **Secure**, or tap **Move** and use the lock beside **New folder**. Confirm once for the selection. To start inside Secure, unlock it and tap **Browse files**. Tap a folder to open it or tick its checkbox to include the whole folder.

After unlocking, tap a photo, video, audio file or supported text file to preview it inside Secure. Use the type filters to include nested folders. Long-press a file for more actions. Unlocking does not publish it to the gallery. **Copy to folder…** creates a shared copy. Copies made by older versions, cloud backups and other duplicates may still exist outside Secure.

Secure locks when Lilac pauses. It uses Android app-private storage and your device lock. **Copy out anything you need before uninstalling or clearing app data.**

In **Settings → Privacy & Security → Secure Folder**, turn on biometric unlock and confirm your current screen lock. If prompted to enroll a biometric, return here after enrollment and enable the option. Your device PIN, pattern or password remains available as a fallback. **Set or change screen lock** changes the lock for the whole phone.

In Browse, tap **Refresh** to reload a folder while keeping the first visible file in view. Each side of a split view remembers its own position. Connected folders use document IDs to find the same item after syncing.

## Start page

Choose **Settings → General → Start page** to open Home, the last folder, a specific folder, a connected folder, a library page or a category on a fresh launch. Home is the default. If you previously enabled **Start in last folder**, Lilac keeps that choice.

Tap **Choose folder** to browse internal storage or a mounted drive. You can also paste an absolute folder path such as `/sdcard/Download`. Tap **Use this folder** to save it. If the saved local folder is unavailable, Lilac opens Home and keeps the path for a later launch. Returning to a running session or rotating the screen keeps your place.

## Landscape browsing

In single-pane **Browse**, landscape windows with at least 416 dp available beside the sidebar show a folder tree by default. The tree follows your current storage drive. An arrow appears only when Lilac finds at least one visible subfolder. Tap an arrow to expand or collapse a branch without changing the file list. Tap a folder name to open it on the right. The two sides scroll independently. When copying or moving, tap a shortcut in **Starred folders** to jump to a saved folder.

Long-press to select, then slide to select a range. To drag the selection, hold still for another 750 ms. In **Settings → Behaviour → Drag and drop**, choose an extra hold of 500–2,000 ms or turn dragging off.

Drop on a folder or **Drop here**. Hover over **Locations** for storage, open tabs and starred folders. Check the destination, tap **Move** to switch to **Copy** if needed, then choose **Confirm** or **Cancel**. Items already in that folder are skipped. After a transfer, tap **Show folder** to see the new items marked with a glowing dot.

In split screen, drag files to an upload area in a browser that supports Android drops. Folder uploads depend on the receiving app. Selections over 250 items and folders on removable drives stay inside Lilac.

Choose the layout in **Settings → Behaviour → Landscape**. The two switches work independently.

- Turn off **Split folder tree** to give a single file list the full browsing area on internal storage and SD cards.
- Turn off **Dual panel in wide landscape windows** to stop a second file list from opening automatically. You can still use the split icon to open or close a second folder.

In landscape, three-dot menus slide in from the side. You can open **Settings** from Home or scroll down to **Tools** in the sidebar. Collapse the panel for extra space, choose a location to leave Settings or tap **Close** to return to the previous screen. [See both layouts](screenshots/README.md#landscape).

## Customize Home

Open **Settings → Home layout**. Drag a handle to move a section and tap the eye to show or hide it. Changes save automatically. Tap **Preview** to try your layout at full size. Tap the pencil to keep editing or the check mark to finish.

- **Storage tools** lets you keep Clean up, Storage or both. Connected folders appear once you pin a folder.
- **Categories** and **Quick access** let you choose individual tiles. Highlighted tiles appear on Home. Hold a Quick access folder on Home or in the layout editor to choose its icon. Choose **Default** and tap **Save** to restore it.
- **Recent files** shows one to six files. To put favorites in that spot, hide Recent files, show **Starred** and drag it into position. You can also show both sections.

**Restore default layout** resets the section order, visibility and tile choices. Your files and stars stay intact.

## Default apps

In **Settings → Default apps**, select Images, Videos, Audio, PDFs, Text files or Office documents. Keep the Lilac viewer, ask every time, use the external chooser or choose a compatible installed app. If an app disappears or cannot handle the format, choose another viewer. When you open a local file in another viewer, Lilac grants temporary read access. The viewer receives a stable Android content URI containing the file path. Players that save bookmarks by URI can recognize the same file on later opens. Moving or renaming a file changes its address. The separate **Share** action uses a fresh link that hides the folder path. Use **Open with** to override a preference once. These choices apply when opening local files in Lilac. Android controls attachments opened by other apps.

**Office documents** defaults to **Automatic**. Lilac looks for a compatible installed app. If no app can open a DOCX, XLSX or PPTX document, choose **Text preview** to read its text. To open local files this way every time, select **Text preview** in the Office preferences. In a ZIP, **Extract and open** saves a separate copy beside the archive and opens it with the same preferences.

The controls under **Lilac Video** are also available from the gear during local video playback. Changes apply immediately and persist across restarts. Turn off **Enable gestures** to pause all swipe and double-tap actions while keeping your individual settings. A single tap always shows or hides playback controls.

## Background activity

Under **Settings → Background activity**, turn on **Continue file transfers** for local copies, moves, ZIP creation and extraction, and GZIP. Use the progress controls to pause, resume or cancel. Cancellation keeps completed items. **Continue photo scans** lets you switch apps during a comparison or an approved batch move. Keep the comparison open in Lilac. Closing that screen stops the scan.

Both options start off. With them off, leaving Lilac pauses active scans and local transfers until you return. **Keep music playing** starts on. You can also change completion alerts or open Android notification settings. Allow notifications for progress controls outside the app. These operations run in the current app process. Force-stopping the app or restarting the device ends the session.

## Fast scrolling

Drag the handle at the edge of a long list to jump through files. The bubble shows your position and the destination filename. The handle shrinks after scrolling and stays hidden on short lists. Switch it off in **Settings → Behaviour**.

## Text editor

Open a UTF-8 text file up to 2 MiB or choose **New → New text file** in Browse. Find moves between exact matches. Use the lower toolbar to undo or redo, or open the menu for word wrap and **Save a copy**. Choose **More → Full screen** to hide the toolbars and system bars. Press Back to show the controls again. A dot beside the name means you have unsaved edits. Save writes the file and keeps it open. Back asks before discarding edits. If another app changes the original, save a separate copy.

## Opening attachments

When a sender offers **Open with**, choose **Lilac Files**. Choose **Always** if Android offers it. Apps that display files internally can skip Android’s chooser. Try **Share** for images, video, PDFs and audio.

Lilac reads the shared file using the sender’s temporary permission. Save a copy to keep it. Changes to shared text are saved to a new document. Pinch or double-tap to zoom into an image or PDF. DOCX, XLSX and PPTX previews show extracted text and values without reproducing the original layout. Large previews may be limited. Use **Open with** for other formats.

## Customize the bars

Turn off **Floating navigation bar** in **Settings → Navigation bars** to dock the bar at the bottom. On wide screens the fixed bar matches the sidebar. Both AMOLED themes use a softer selection highlight.

In **Settings → Navigation bars**, open **Main navigation** or **Browse tools**. Drag the dotted handle to change the order. Switch a row off to move it to Available. Enable a replacement there. Home and Browse stay available. Browse supports one to seven tools. Reset to default restores just the bar you are editing.

## Google Drive backup and import

Install Google Drive and sign in. Open **Settings → Data & Backup**. Android’s file picker lets you select the storage provider in its side menu. Select Drive and your destination account each time. Lilac keeps no Google password or account token.

- **Back up a folder** lets you choose a subfolder and saves a dated, unencrypted ZIP with subfolders and hidden files. It excludes Secure, the Bin, files outside the selected folder and app settings. The backup supports up to 10,000 entries and 2 GiB uncompressed. Leave free space for a temporary ZIP. Keep the app open and check that Drive finishes syncing before deleting any local copy.
- **Restore a ZIP backup** unpacks to a new **Restored files** folder in the location you choose. Existing files stay in place. A repeated restore creates a numbered folder.
- **Import files from Drive** copies selected files to a folder you choose. You can also use **Save a copy to…** from a file menu to export a single file.

## Updates

**Settings → About & GitHub updates** shows the installed version and its release highlights offline. **Check now** requests stable release information from GitHub. File contents stay on the device.

- **Update prompts** are on by default. Lilac respects an existing preference to disable launch checks. Choose **Review update** to go to Settings or **Later** to dismiss the prompt.
- **Auto-update** is off by default. Turn it on to download the next APK over your current connection, including mobile data. With either switch enabled, Lilac checks GitHub when you open the app, up to once a day after a successful check. Turn both off for manual checks only.
- Lilac verifies the SHA-256 digest, package name, version and signing certificate. For a prepared update, tap **Install**. If Android requests permission to install from Lilac Files, allow it, return to Settings and tap **Install** again. Android handles confirmation.

## Organize local files

**Batch rename** appears under **More** when you select multiple items. **Number** assigns a base name and a starting number in selection order. **Replace** changes literal, case-sensitive text. **Affixes** adds a prefix, suffix or both. File extensions stay intact. Scroll through the preview, then tap **Rename**. Resolve name conflicts or deselect nested items before continuing. Open **Browse → More → Undo rename** to reverse the last batch while those files remain unchanged.

**Tags** works on a single item or a selection. Tap an existing tag, or type one and press **Save tags**. A count shows when only some selected items have a tag. Leave it alone to preserve those assignments, tap once to tag every selected item or tap again to remove it from all of them. You can also use the tag icon in the photo or video viewer. Tap the Lilac logo on Home and choose **File tags**, or enter a query like `tag:design review`. A search started in Browse uses the current folder.

**Customize folder** appears in a local folder’s menu. Choose a color and icon, preview the result and tap **Apply**. To return to the default, tap **Reset** and **Apply**.

Lilac stores these labels and styles privately on this device. They follow local items moved or renamed in Lilac and return with Bin restores. Copies, exports and backups contain only the files. Moving or replacing a file outside Lilac can leave its labels associated with the old path. Clearing app data removes them.

## Feedback

Open **Settings → Feedback** beside Support. Choose **Suggestion** to explain an idea or **Report a bug** to describe what happened, what you expected and how to reproduce it. Bug reports include the installed app version and Android version. Switch between forms without losing either draft in the current session.

Use **Browse existing issues** to check for earlier reports. Remove private details, then tap **Review on GitHub** to open a prefilled issue. Sign in, review the text and add any screenshots before submitting. Issues are public. Use **Copy draft** if signing in clears the form. For long descriptions, Lilac copies the body for you to paste. **Clear draft** clears only the selected form.

## Support

Open **Settings → Support → Donate with UPI**. Android opens your preferred UPI app or offers a choice. Enter an amount and verify **Sawaransh Mittal** before confirming in the payment app.

If the app cannot open the link, use **Copy UPI ID** or scan the QR with another phone. You can also use [Buy Me a Coffee](https://buymeacoffee.com/sawaransh). [More ways to help](../SUPPORT.md).

## Reading and archives

Open a local PDF to read it at the last viewed page. Swipe between pages at normal zoom, drag the slider or tap the page counter to jump. Pinch or double tap to zoom. Drag while zoomed to pan.

Choose **Compress to ZIP** on a file, folder or selection. Enter a name, choose the destination and tap **Create archive**. The archive opens for inspection. While browsing a ZIP, choose a file to extract it or use **Extract all** for a new folder. A PDF up to 256 MiB can be read using a temporary copy. ZIP extraction supports 10,000 entries and 2 GiB of expanded data. GZIP works with individual files.

## Installing an APK

Tap a local APK to open Android’s installation prompt. Android may ask whether to allow installation from Lilac Files. You still confirm the installation in Android. To inspect a package first, open its file menu and choose **Package details**.

## Media viewing

Images and Videos open newest first by modification time. Use the folder button to browse the corresponding folders. Tap a media tile to open it or hold to select. In the viewer, tap to hide controls, use the info button for dimensions and file details, or open the overflow menu for file operations.

Tap the brush to open Lilac’s editor. **Crop** includes Flip H, Flip V and Reset all. **Adjust → Hue** shifts colours. **Save Copy** leaves the original intact. For video, Hue and Flip require a compatible SDR decoder and H.264 encoder. **More** opens the original in a compatible installed editor. Save a copy first if you want to edit your changes in another app.

Swipe between photos, double-tap or pinch to zoom, swipe up at normal zoom for details and down to return. Large images are sampled to fit a bounded memory budget. Animated formats show a still preview.

By default, double-tap either side to jump ten seconds. Drag horizontally to scrub, vertically on the left for brightness, or vertically on the right for player volume. Tap the gear to swap sides, set the skip interval (5–30 seconds), adjust the seek distance for a full-width swipe (30 seconds to 5 minutes), or keep controls visible. The on-screen rewind and forward buttons always jump ten seconds. Turn **Fast seeking** off for finer control over long jumps. The speed button cycles through rates. Captions depend on tracks exposed by the Android player.

## Music player

For local tracks, open the player menu and tap **Sync lyrics**. Type or paste one line per lyric, tap the first line and start playback. **Stamp** records the current time and advances to the next line. To correct a line, tap it and use **−50 ms**, **+50 ms** or **Clear time**. **Save** writes a matching .lrc file beside the song and asks before replacing an existing file.

In WhatsApp, download the MP3 or FLAC attachment, tap it and choose **Lilac Files**. If WhatsApp offers **Share** for the audio file, you can choose Lilac there too. Press Back to return to the sending app while playback continues. Playback uses the temporary read access supplied by the sending app. The player does not import the attachment or scan the chat folder. Save a local copy before editing tags or adding a separate LRC file.

Tap a local audio file to play it. Lilac queues playable audio files in that folder in filename order. Swipe left or right over the cover or lyrics to change tracks. Tap repeat to cycle between off, folder and track. The progress line moves while playing. Drag it to seek or use the ten-second jump buttons.

Swipe down on the cover or tap the down arrow to keep listening while browsing. Tap the mini-player to return. The × stops playback. Android’s media panel and lock screen can also control playback. Lilac uses a media playback foreground service and a wake lock during playback. Disconnecting headphones pauses playback. A session paused for 30 minutes closes.

### Follow lyrics

Tap **Lyrics**, tap the cover or swipe up on it. For a track named `Morning.mp3`, place `Morning.lrc` beside it. Lilac checks that file before embedded MP3 USLT or FLAC lyrics. Use a timestamp such as `[00:18.50]` before each line. Lines at the same time appear together. Tap a timed line to seek. Scroll ahead to read and auto-follow resumes after a short pause. Untimed text scrolls manually.

### Optional online matching

Tap the cloud in the player and choose **Enable automatic matching**. When lyrics are missing, Lilac sends the title (or filename stem) and artist to [LRCLIB](https://lrclib.net/). For missing covers it searches [MusicBrainz](https://musicbrainz.org/) by album and artist and requests artwork from [Cover Art Archive](https://coverartarchive.org/) using the matching identifier. No audio is uploaded. Results depend on available metadata, connectivity and catalogue coverage. Tap the cloud again to switch matching off.

### Edit a track

Open **Player options → Edit track** for an MP3 with standard ID3v2.3 or v2.4 tags, an untagged MP3, FLAC, OGG or Opus file. Edit the title, artist, album, album artist, genre, embedded lyrics or cover. Online matches appear in the editor for review. **Save** writes the displayed metadata into the file. Replacing artwork or embedded lyrics replaces all tags of that kind. A separate LRC file stays unchanged and still takes priority. New covers are stored as JPEG. Saving requires space for a temporary copy alongside the original. Unsupported tags or a changed file can prevent saving.

## Selection and gestures

Long-press a file under **Recent files** on Home to start selection. A banner at the top shows the selection count. Tap additional rows to select them. The bottom bar offers Copy, Move, Select all, Bin and More. Select all applies only to the displayed recent files. Press Back to clear the selection.

For the combined size of selected files and folders, open **More → Details**. The total includes hidden files inside folders. Selecting a folder and one of its contents counts that file once. If any entries are unavailable or linked, the sheet shows a partial total. Dismiss the sheet to stop calculating and keep your selection.

Pinch inward in a grid to fit more files per row. Spread two fingers to enlarge the tiles. Gallery and file grids remember separate column counts. To turn this off, go to **Settings → Behaviour → Pinch to resize grids**. Pinching is inactive in split view, lists and selection mode.

When Android provides predictive back progress, drag from the screen edge to preview the motion and reverse the gesture to cancel. Swipe down from a sheet handle to dismiss it.

**Bin** keeps each item for 30 days by default. Tap an item’s menu to see when it was moved and when it becomes eligible for permanent deletion. Lilac checks on opening the app and the Bin, and asks Android to check daily in the background. Android can delay background work. The boot permission lets Android retain that schedule across restarts.

Turn off **Settings → Memory & Storage → Auto-delete Bin items after 30 days** to keep items until you restore or permanently delete them. Turning it back on removes overdue items. For items from older versions, Lilac uses the date of the individual Bin folder created at the time of the move. **Empty bin** asks you to confirm the number of items. It permanently deletes all tracked items, including folders and their contents.

Moving items to the Bin, deleting private copies and permanently deleting files show a top banner. Batch operations show the number processed. Check the final count for any skipped files. Tap or swipe up on the completed banner to dismiss it early.

In categories, recent files and Starred, hold a file to turn the bottom navigation bar into selection controls. Tap the center icon to select all. Back clears selection and restores the navigation icons. In Bin the bar offers Cancel, Select all, Invert, Restore and Delete permanently.

Selection updates visible checkmarks and actions in place. Tap an icon or hold a row, then tap more rows. **Invert** flips the selection in the same panel. Back cancels selection without a folder scan. Switching list and grid layouts reuses the loaded results.

Drag a sheet down by its handle to dismiss it. Swipe between photos or PDF pages in the preview. Short transitions and gesture feedback follow Android’s animator duration setting.

## Search and storage cleaner

Tap Search on Home for all indexed files or in Browse for the current folder. In the floating search field, type a query or choose **Last 7 days**, **PDF documents** or **Large files** below it. Combine words in any order, for example `april invoice ext:pdf in:download`. Tap a type chip or use filters for date, minimum size and subfolders. Lilac keeps a disposable metadata index in its private cache. Results can change as the index refreshes. A scan covers up to 60,000 entries. If results are partial, start a search inside a smaller folder.

Tap **Clean up** on Home. Review files of 100 MB or more, downloads older than 90 days, APK installers and zero-byte files. These categories can overlap. Hold a file to select it and use the Bin action to review the move. Storage is reclaimed after emptying the Bin.

## Duplicate photos

Open **Home → Clean up → Duplicate photos** or choose **Duplicate photos** in Browse options. Choose **Exact copies** for identical files, including renamed copies. Choose **Similar photos** for different versions or nearby shots.

1. Include folders and exclude any subfolders you want to skip. Tap **Scan photos**. Results arrive in groups while the rest of the scan continues.
2. Use the sort icon for the largest potential savings first. **Camera first** prefers a copy in DCIM/Camera, then the oldest modification time. You can also choose Newest or Oldest. Starred files are always protected. Hold a copy to choose it yourself.
3. Tap **Mark extras** to apply the rule to the displayed groups. Manual choices stay intact. New arrivals stay unmarked. Check all selections in **Review**, including groups outside the search filter. Tap a marked copy to spare it.
4. **Move to bin** verifies each pair again. Changed or missing files can prevent a move. **Undo last batch** restores the last successful batch from this review. Once you leave the review, use **Bin** to restore individual files. Space is reclaimed only after permanent removal.

See [how matching works and how to reuse the engine](photo-cleanup.md).

**Similar photos** compares small previews locally by shape, color and brightness patterns. Open it from **Home → Clean up** for the entire library or **Browse → More options → Compare similar photos** for one folder and its subfolders.

Choose folders before scanning. Uncheck **Internal storage** to start with none selected. Check a folder to include its contents and subfolders. Tap its arrow to exclude specific subfolders. A minus sign means part of a folder is selected. Tap **Scan photos** to compare across all included folders. **Scan again** lets you change that selection.

Start reviewing as soon as the first match appears. Similar photos can differ, so nothing is marked until you choose.

1. Tap **Keep** to choose the photo with the most pixels, the newest, the oldest or the largest file. Dates use file modification time. Tap **Mark extras** to apply the rule to the groups currently shown. Searching matches whole groups, including photos outside the matching folder. Tap **Mark group** for just one group.
2. To choose a keeper yourself, hold its row or thumbnail. You can also tap the thumbnail, swipe to compare and tap **Keep this**. Either action marks the rest of that group except starred photos. Tap individual rows to adjust marks. Bulk marking skips groups you edited manually. New arrivals stay unmarked.
3. Tap **Review** to see all marked groups, including selections made before filtering. Tap a marked row to spare a photo. **Move to bin** rechecks the files before moving them. At least one photo stays in each group. Results that arrived during review appear afterward.

The stop button in the upper right ends the scan and keeps the results found so far. Leaving the comparison screen closes that session. To look for byte-for-byte matches use **Exact duplicates**.

When you move a photo to the Bin from its viewer, the top banner confirms the move. The next photo opens automatically, or the previous one if you reached the end.

## Shortcut names and icons

In **Home → Storage**, tap the pencil beside a drive or connected folder. Enter a label and pick an icon, such as Terminal for a Termux folder or USB for a flash drive. Tap **Save**. Use **Reset → Save** to go back to the original name and icon. These choices affect only Lilac shortcuts.

In **Storage & connected folders**, the sidebar or Locations, hold an SD card, USB drive or connected folder such as Termux. Drag it above or below any other shortcut, or release without dragging to edit its name and icon. Hold near the top or bottom to scroll. Internal storage stays first. The shortcut order survives restarts and applies to Home shortcuts too. Star a drive to keep its place and reorder it while disconnected.

In **Search this folder**, tap **Sort** to choose name, modified date, size or type, then choose ascending or descending and tap **Apply sort**. This order is saved separately from global search.

For a bookmarked local folder, open its file menu and choose **Edit shortcut**.

## SD cards and USB drives

Each SD card or USB drive mounted by Android appears inside the storage card on Home. Its bar shows the fraction used and the numbers show used space / total capacity. Tap the row to browse the drive. Disconnected drives have no meter.

Open **Home → Storage** after Android mounts your card or USB drive. Tap its name to browse or the star to keep a shortcut even while it is disconnected. If you disconnect the current drive, Browse returns to internal storage. Read-only drives can be browsed and copied from.

To enter a path, use **Browse → More → Go to folder** and enter the path shown under the drive name followed by the folder, for example `/storage/1234-ABCD/DCIM`. The Android alias `/sdcard` points to primary shared storage. For a search on removable storage, open the drive in Browse first. Home categories still use internal storage.

Use **Copy** to transfer files between drives. Check the copy before deleting the original. Items moved to Bin stay on their original drive. Connect the drive again to view or restore them.

## Connected folders

For Termux, open **Home → Storage → Connect Termux folder → Choose folder**. In the Android picker, open the side menu, tap **Termux**, select a directory and choose **Use this folder → Allow**. The shortcut appears on Home. Typing `~/` in **Go to folder** also starts this process. Android requires you to grant access to the directory through the picker.


When another app opens Lilac’s file picker, connected folders appear beside local storage unless the app requests local files only. Tap a folder chip to browse, search or sort. Selections stay checked across folders. You can save files where the provider allows it. Individual connected files are shared through temporary links that expire after 24 hours or lose access when you disconnect the folder. Folder access is scoped to the chosen branch.

Open **Home → Storage → Connect folder**. If you enabled the DocumentsUI override, Lilac temporarily enables Android’s picker with Root or Shizuku and restores the override after selection or cancellation. Choose a provider and tap **Use this folder** in Android’s picker. If the provider grants ongoing access, the folder appears on Home and in Locations. Disconnecting a folder removes its shortcut and permission while leaving its files in place.

Tap folders to enter them and use breadcrumbs or Back to return. Search filters the current folder. Tap an image to preview it, or open other files in a compatible app. Hold a file for options including saving a local copy. Upload, folder creation and rename depend on provider permissions.

If Google Drive or another provider offers only individual files in the Android picker, use **Import individual files**. This creates local copies. Lilac does not sign into your Google account directly or sync an entire drive in the background.

## Find duplicates

Open a folder in **Browse** and choose **More → Find duplicates** to scan it and its subfolders. Start at Internal storage for a wider scan. The finder skips empty files and the Bin, respects your hidden files setting and compares contents even when filenames differ.

Search by name or folder. A match brings up the entire group so you can compare paths and dates. Tap individual copies to mark them, or choose **Keep oldest** or **Keep newest** and tap **Select extras**. Bulk selection affects every copy in the displayed groups, including copies in other folders. Changing the rule updates automatic selections in the displayed groups.

**Review** shows all marked groups, even those hidden by your current search. Check the rows marked **Keep** and **Move to bin**. Go back to adjust your choices. Lilac rechecks both copies before each move and skips pairs it can no longer verify. Empty the Bin to reclaim storage once you have confirmed the remaining files are the ones you want.

## File operations

1. Tap **Connect storage**. Browsing shared files requires Android’s All files access. Android still restricts some directories. Local file management works offline. The internet permission lets Lilac check GitHub releases manually or when either update switch is enabled.
2. In Browse, choose **More → New tab**. The tab strip appears when two or more tabs are open. Long-press a tab to clone, reorder or close tabs. Tap the folder title to enter a path. Long-press it to copy the path.
3. Tap a file name to open it. Tap the icon or hold the row to select it. Hold and drag across rows or tiles to select a range. Drag back to shrink it, or start on a selected item to deselect a range. Hold near the top or bottom to scroll. You can also hold another row to extend the selection. Select multiple items and use **More** for batch rename, tags, ZIP, share and invert. **Copy path** copies selected paths in order as one line of single-quoted shell arguments, for example `'/Music/Track 01.mp3' '/Music/Track 02.mp3'`.
4. Tap the split icon to browse two folders. Tap the inactive header to switch the active panel. Hold a file icon and drag onto a folder or panel header, then choose **Copy here** or **Move here**. Alternatively select items and use the transfer button in the destination header.
5. Open **More** to undo the last move or rename. Copies get a numbered suffix on name collisions. A stopped batch keeps already completed changes. Enable **Continue file transfers** in Background activity to switch apps during a local transfer.
6. In **Settings → Behaviour**, choose pull-down behaviour, per-folder sorting, thumbnails and other controls. **Remember sort order per folder** keeps sorting independent while Browse uses the same list or grid layout across folders. Under **Look & Feel**, turn **Phone colours** on to replace the default lilac palette with your system colours. Choose **AMOLED** for a pure black background or **AMOLED · Monochrome** for a grayscale interface. Both AMOLED options keep the media controls neutral and the Settings background black. Monochrome pauses phone colours until you change themes. **Other storage & cloud** connects Android document providers. Import a copy for local editing, then use **Save a copy to…** to export.

**Before uninstalling or clearing data**, use **Settings → Data & Backup → Recover previous files** if you used Workspace in earlier versions. This copies your private files, including hidden items, into a new shared folder. **Recover previous Bin** copies deleted items separately. These options appear only when previous data exists. Restore any current Bin items you need. Lilac stores these in `.LilacBin` with original paths recorded in app preferences. Clearing data loses that mapping.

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

The script looks for a private key and password file under `.signing/`. If absent it creates a new pair. Keep this directory private and back it up separately. A new key or Gradle debug key cannot update the supplied APK in place. Recover any older private files before changing signing identities.

## Code map

| Source | Responsibility |
| --- | --- |
| HomeIndex.java | Background category counts and the six most recent files |
| DocumentActivity.java, AttachmentPlayer.java, AttachmentView.java, Documents.java, OfficePreview.java | Full-screen editor and shared documents |
| Main.java | Activity, appearance, local browsing, bin and operation results |
| MediaStage.java, PhotoSurface.java, Movie.java and VideoSettings.java | Immersive media controls, photo paging, image decoding and video gestures |
| FileCell.java and Motion.java | Reusable file rows and tiles, selection feedback and transitions |
| Navigator.java | Tab navigation, gestures, history, panels and drag targets |
| Disk.java | Path checks, transfers and archive operations |
| BatchRename.java and Organize.java | Rename previews, local tags and folder styles |
| Tools.java and Undo.java | Search options, hash tools, batch actions and reversal of moves or renames |
| Providers.java and Reader.java | Android storage providers, export and temporary read grants |
| Builtins.java and Tables.java | Local previews, playback, archive browsing and SQLite viewer |
| RunTest.java and DiskTest.java | Android 17 view workflows and standalone filesystem tests |

Material Symbols Rounded vectors were converted from @material-symbols/svg-400 0.51.0. Apache 2.0 licence included. The Gradle wrapper is also distributed under Apache 2.0.
