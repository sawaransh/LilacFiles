# Changelog

## [3.1.9](https://github.com/sawaransh/LilacFiles/releases/tag/v3.1.9) · 2027-01-02

- **Extended Archive Engine & In-Place Extraction (#80):** Browse and extract ZIP, 7z (including password-protected AES-256 7z), RAR (RAR5 & RAR4), TAR, TAR.GZ, TAR.XZ, TAR.BZ2, GZ, XZ, BZ2, and AES-256 `.lzip` archives offline. Added space-saving **Extract in place** using disk-backed streaming and progressive file truncation to free archive disk blocks as extraction progresses, plus multi-format archive creation (`ZIP` with compression levels, `TAR.GZ`, `TAR.XZ`, `TAR`, and `AES`) with optional original cleanup.
- **Redesigned Visual PDF Toolbox:** Overhauled PDF Toolbox into a cohesive full-screen workspace accessible directly from Toolbox, PDF menus, and the built-in PDF reader — featuring a visual page organizer/rotator/splitter grid, multi-folder PDF merger, live-page draggable & resizable signatures with ink colors, live-preview watermarks & page numbering, PDF size reduction presets, and visual Images ↔ PDF converters.

## [3.1.8](https://github.com/sawaransh/LilacFiles/releases/tag/v3.1.8) · 2027-01-02

- **Smart Recent files (#112, #113):** Recent files now surfaces new downloads, screenshots, documents, APKs, and received WhatsApp/Telegram media while automatically filtering out stickers, `.nomedia` folders, `Sent`/`Private` clutter, caches, and temp files.
- **Recent / Opened toggle & folder hiding:** Switch between **Recent** and **Opened** directly on the Recent files screen (or choose the Home default in Settings → Home layout), and hide any noisy folder from Recent in one tap.
- **Sidebar polish:** Replaced "Locations" with "Lilac Files" at the top of the sidebar and moved Settings to a balanced icon button at the bottom-right.

## [3.1.7](https://github.com/sawaransh/LilacFiles/releases/tag/v3.1.7) · 2027-01-02

- Replaced the Invert selection icon with a distinct target icon (#110) so it is no longer confused with Refresh.
- Reduced the width of the side panel for cleaner proportions and more content space.
- Moved the Settings button to a dedicated, accessible pill at the bottom-left corner of the side panel.

## [3.1.6](https://github.com/sawaransh/LilacFiles/releases/tag/v3.1.6) · 2027-01-02

- Dragging now takes an extra 750 ms after selection. Adjust the delay from 500 ms to 2 seconds or turn dragging off in Settings → Behaviour → Drag and drop.
- Review the destination, switch between Move and Copy, then confirm or cancel. Dropping items into their own folder skips them.
- Tap Show folder after a transfer to find the new items marked with a glowing dot.
- Join Discord from Settings, Support or Feedback.

## [3.1.5](https://github.com/sawaransh/LilacFiles/releases/tag/v3.1.5) · 2027-01-02

- See the size of one item or the total for a selection, with smoother transitions as you add or remove files.
- Customize both list rows and grid tiles with live previews. Enable Size to see folder totals. Category folders count only matching files.
- Dual panel now sits between Layout and Refresh. Details and file information panels keep scrolling without the grey scrollbar.

## [3.1.4](https://github.com/sawaransh/LilacFiles/releases/tag/v3.1.4) · 2027-01-02

- Tap the info icon in folders or categories to customize list rows. Pick fields in display order and preview the result. Turn custom details off to restore the original layout. Grid cards stay unchanged.
- Select multiple files to see their combined size below the count. Lilac measures folders in the background, avoids double-counting nested items and marks incomplete totals.

## [3.1.3](https://github.com/sawaransh/LilacFiles/releases/tag/v3.1.3) · 2027-01-02

- File information now groups embedded tags, camera settings, technical details and file properties into collapsible sections. Long-press a value to copy it.
- Inspect photos, videos and local tracks without leaving the viewer or interrupting playback.
- See available titles, authors, artists, original dates, descriptions, comments, genres and languages. Fields vary by file and format.

## [3.1.2](https://github.com/sawaransh/LilacFiles/releases/tag/v3.1.2) · 2027-01-02

- Recent files now shows only files you open in Lilac, most recent first. History starts empty after this update. Background downloads and app activity no longer fill the list.
- Documents and Archives now group files by folder by default. Nested folders show their parent and file count. Tap the folder icon to switch to a flat list. Lilac remembers your choice for each category.

## [3.1.1](https://github.com/sawaransh/LilacFiles/releases/tag/v3.1.1) · 2027-01-01

- **Universal background thumbnails:** Preview thumbnails now load and cache asynchronously across Browse (list, grid and dual-pane), Home, Categories, Search, Content & Date Search, Bin and Secure — covering images (including RAW/TIFF/PSD/ICO), videos, audio cover art, PDF first pages, APKs and split-APK bundles, SVG/SVGZ vectors, EPUB/CBZ covers, Office/OpenDocument files, CSV/TSV sheets, and text/code files, with clean type-icon fallbacks.
- **Reduce size in photo & video editors:** Added **Size** controls and a live **Original → Estimated new size** comparison card to both editors (and file menus), with **High**, **Medium**, **Small** and **Target size (MB)** presets, unconstrained quality (`5%–100%`), format (`JPEG`, `WebP`, `PNG`), resolution (`1080p`/`720p`/`480p`/`360p`, scale percentages and custom `Width × Height`), bitrate (`Mbps`) and frame-rate (`FPS`) options, saving as a copy by default.
- **Sharp High-DPI PDF zoom & smooth gestures:** Upgraded `PdfStrip` with crisp screen-DPI base pages, on-demand 1:1 High-DPI vector viewport re-rendering up to `8×` zoom, zero-jitter focal pinch/pan handoff, and 2D inertial fling.
- **High-fidelity Excel & PowerPoint previews:** Preserved Excel column widths, row heights, theme/tint/indexed colors, cell borders, fonts, number formats, floating worksheet images and vector SVG charts, and upgraded PowerPoint with `<AlternateContent>` unwrapping, 5-tier master/layout typography cascades, color modifiers, CSS gradients, SmartArt diagrams, charts, tables and vector shapes/connectors.

## [3.1.0](https://github.com/sawaransh/LilacFiles/releases/tag/v3.1.0) · 2026-12-31

- Swipe through the new first-run guide or skip it. Revisit it from Settings → Quick tour.
- Choose a start page in Settings → General. Open on your last folder, a connected folder, a category or a library view.
- Customize the optional Browse toolbar under Settings → Navigation bars → Browse tools. Your usual navigation stays in place by default.

## [3.0.13](https://github.com/sawaransh/LilacFiles/releases/tag/v3.0.13) · 2026-12-31

- Hold and drag sidebar headings to move entire sections, or drag individual items within a section. Your layout stays in place across restarts.
- Hold a folder without dragging to edit its shortcut.
- Keep your chosen video speed when switching to background audio and back.
- Return to video with a smoother transition from the mini-player or full audio player.

## [3.0.12](https://github.com/sawaransh/LilacFiles/releases/tag/v3.0.12) · 2026-12-31

- Zoom and swipe through private photos, read PDFs and Office documents, and list ZIP contents in Secure Folder.
- Restore new imports to their original locations. For older items, use Move to folder.
- Scroll continuously through PDFs, even while zoomed in.
- Pinch a file grid to resize it, then release to settle the columns.
- Open Settings from the sidebar header. Categories are hidden by default.

## [3.0.11](https://github.com/sawaransh/LilacFiles/releases/tag/v3.0.11) · 2026-12-31

- Return to video from the mini-player, the full audio player or the original file. Playback continues from the audio position.
- Even spacing between brush colors in the photo and video editors.
- Smoother tab changes, sorting and detail transitions in App Manager.
- Storage Analyzer animates usage bars, keeps your position when going back and refreshes in place.

## [3.0.10](https://github.com/sawaransh/LilacFiles/releases/tag/v3.0.10) · 2026-12-31

### Seamless Office gestures, universal format detection & broad format support (#81), Storage Analyzer revamp (#54), and PiP upgrades

- **Seamless Office gestures & layout engine:** Removed letterboxed `WebView` clipping on presentations so `PPTX`/`PPT`/`ODP` slides zoom smoothly across the full screen in portrait and landscape, added single-finger horizontal slide swipe when unzoomed, upgraded spreadsheets (`XLSX`/`XLS`/`ODS`/`CSV`/`TSV`) with natural cell sizing, native 2D scroll + pinch-zoom (`0.2x`–`6x`), sticky row & column headers, a **Fit / 100%** toggle, a scrollable **1-tap Sheet / Slide pill bar**, **Find in document**, and recursive `<grpSp>` group-shape rendering.
- **Broad zero-dependency format support (#81):** Added pure-Java OLE2 Compound File rendering for legacy **`.doc`**, **`.xls`** (BIFF8 multi-sheet), and **`.ppt`**, visual HTML rendering for OpenDocument (**`.odt`/`.ods`/`.odp`**), OOXML macro/template/slideshow variants, **`.rtf`**, interactive **`.csv`/`.tsv`** tables (with 1-tap raw text edit), **SVG/SVGZ** zoomable preview with backdrop switcher, **ICO/CUR, TIFF, Camera RAW previews (`.dng`, `.cr2`, `.nef`, `.arw`, `.orf`, `.rw2`, `.raf`), `.psd`, and Netpbm**, **`.apks`/`.apkm`/`.xapk` split-APK bundle installation**, and **vCard (`.vcf`), iCalendar (`.ics`), and X.509 certificate** viewers.
- **Universal File Detection & Inspector (#81):** Deep magic-byte, ZIP central-directory, and OLE2 stream sniffing automatically routes misnamed, `.bin`, or extensionless files to the right built-in viewer, backed by a **Universal File Inspector** workspace with header inspection, 1-tap extension repair, readable strings preview, hex viewer, and checksums.
- **Storage Analyzer & perceptual similar-photo engine (#54):** Full-screen **Storage Analyzer** workspace with *Overview & cleanup* and *Folder usage* tabs, multi-volume switcher, cleanup cards, redesigned scan-scope folder selector, integrated exact + similar photo grouping, and upgraded `64×64 → 9×9` 128-bit 2D gradient dHash + exposure-normalized YCbCr NCC matching.
- **Video PiP & UI polish:** Added **Background audio** (`MusicService` handoff) and **Next video** actions directly in Picture-in-Picture, preserved true portrait/landscape video aspect ratios in PiP, and introduced a dedicated chain-link **Copy path** icon across all menus.

## [3.0.9](https://github.com/sawaransh/LilacFiles/releases/tag/v3.0.9) · 2026-12-30

### Sidebar customization (#98), portrait & landscape grid columns (#91), and file picker thumbnails (#95)

- **Full modular Sidebar customization (#98):** Added a **Sidebar** settings screen under *Appearance & Layout* (between *Home layout* and *Navigation bars*) driving both the wide/desktop side panel and the portrait Locations drawer. Reorder or show/hide **Storage**, **Starred folders**, **Quick access**, **Categories**, **Library**, **Tools**, and **Visited folders**, toggle or reorder individual items inside each section, keep **Settings** independent so hiding **Tools** never locks out Settings, and pin desktop-style **Starred folder** bookmarks with custom labels and 16 category icons (*Photos, Videos, Music, Code, Terminal, Cloud, Books*, and more).
- **Separate Portrait & Landscape grid columns (#91):** Pinch-to-resize and **Settings → Behaviour → Grid columns** now remember separate column counts for portrait and landscape across Browse, Albums, Photos, Secure, and connected folders. On external displays and Samsung DeX, fullscreen and wide windows (`width >= 520dp` and wider than tall) use the landscape preference, while tall or narrow floating windows automatically switch to the portrait preference.
- **System file picker thumbnails & remote alignment fix (#95):** Added asynchronous image, video, audio cover art, PDF first-page, APK icon, and remote SAF thumbnails to `FilePickerActivity` and `LilacDocumentsProvider`, added **Camera** and **Screenshots** quick chips when present, and fixed the horizontal `translationX` shift bug when opening remote folders.

## [3.0.8](https://github.com/sawaransh/LilacFiles/releases/tag/v3.0.8) · 2026-12-30

### Quick access icons, drawing colors and navigation (#93)

- Hold a Quick access folder on Home or in Home layout settings to choose its icon. The side panel uses the same icon.
- Pick brush colors from a grid in both editors. Selecting a color switches from Mosaic to the pen.
- Star selected items beside Bin. Hold Starred in Browse to bookmark the current folder.
- Simplified Home and selection controls. Compare folder is now in the folder menu. Import files stays under +.

## [3.0.7](https://github.com/sawaransh/LilacFiles/releases/tag/v3.0.7) · 2026-12-30

### Photo orientation and gallery gestures (#100)

- Photos retain their camera orientation in the editor and saved copies.
- Twist a photo with two fingers in the gallery to snap to 90° steps. Tap Save to update the original or Cancel to undo the turn.
- In-place rotation supports writable JPEG, static WebP and static PNG files. PNG metadata may be removed.
- Smoother rotation and more space between tools in the photo and video editors.

## [3.0.6](https://github.com/sawaransh/LilacFiles/releases/tag/v3.0.6) · 2026-12-30

- Browse Secure in list or grid view. Filter by file type across nested folders and sort by name or date.
- Unlock once to preview photos, videos, audio and text inside Secure. Leaving the app locks Secure again.
- Insert tabs with the keyboard or the new Tab button in the editor. Keyboards that send Android’s Next action now insert a tab in the document.

## [3.0.5](https://github.com/sawaransh/LilacFiles/releases/tag/v3.0.5) · 2026-12-30

### Photo & Video Editor fixes & new tools (#99)

- **Strict media-bounds drawing & clipping (#99):** Restricted drawing and crop overlays in both the Photo Editor and Video Editor strictly to the displayed media bounds so strokes cannot start or bleed into letterbox margins outside the image or video frame.
- **Fixed Video Editor `Crop` tab alignment (#99):** Removed `CENTER_HORIZONTAL` layout gravity inside the scrollable mode-tab strip so the leftmost **Crop** button is never clipped off-screen when tabs overflow narrow portrait screens.
- **Mosaic / Pixelate censor brush (#99):** Added a **Mosaic brush** tool alongside the Pen under **Draw** in both the Photo Editor and Video Editor (with live pixelated preview and full-resolution mosaic block export for both photos and SDR H.264 videos).
- **Unsaved changes confirmation popup (#99):** Pressing Back or Close after making edits now prompts before leaving, with **Cancel** (stay in editor) and a red-highlighted **Discard changes** button.
- **Pinch-to-zoom while cropping & drawing (#99):** Added smooth two-finger focal-point pinch-to-zoom (`1×–6×`) and two-finger panning on the **Crop** and **Draw** canvases, automatically discarding accidental pre-pinch single-finger taps.

## [3.0.4](https://github.com/sawaransh/LilacFiles/releases/tag/v3.0.4) · 2026-12-30

### Private Secure Folder moves & viewer, SDR video transforms, audio tags, and player & gallery polish

- **True private Secure Folder (`Secure`, `SecurePreview`, `Folders`):** Moving files or whole folders to **Secure** now moves originals out of shared storage into app-private storage without publishing private paths to MediaStore. Added a **Browse files** multi-select importer inside unlocked Secure, nested folder navigation, a **Move to Secure** shortcut in the folder picker and drag bar, and an isolated `FLAG_SECURE` private photo/video viewer that locks immediately when Lilac pauses.
- **Photo & Video Editor upgrades (`PhotoEditor`, `VideoEditor`, `EditorPreview`, `VideoTransform`, `MediaEditors`):** Added **Hue** color-shift adjustment, moved **Flip H**, **Flip V**, and **Reset all** into the **Crop** strip, added installed external editor launchers under **More**, switched video preview to `TextureView` (`EditorPreview`) so live mirror, adjustment, and filter transforms render directly on video frames, and added a zero-dependency `MediaCodec` SDR H.264 video transform pipeline for exporting mirrored and hue-shifted clips alongside lossless remuxing.
- **Music player, lyrics & audio tags (`MusicPlayer`, `LyricList`, `SongEditor`, `TagWriter`):** Added a smooth morphing minimize animation from the full-screen player into the floating mini-player capsule, pixel-accurate tapped-lyric scrolling with press feedback, and **Album Artist** + **Genre** tag editing across MP3 (ID3v2), FLAC, OGG, and Opus.
- **Gallery & text editor polish (`GridMotion`, `DocumentActivity`, `AlbumRows`, `FileCell`, `DeleteBanner`):** Remember pinch-to-resize column counts independently for album cards vs. inside-album photo grids, insert literal tabs (`\t`) on `KEYCODE_TAB` in the text editor, keep inner album thumbnails sharp edge-to-edge with hardware outer-corner clipping and inset rounded selection cards, fold WhatsApp/Android clutter folders inline inside the scrollable albums view, and display file-action progress with a rightmost circular filling percentage ring on a full-stadium capsule.

## [3.0.0](https://github.com/sawaransh/LilacFiles/releases/tag/v3.0.0) · 2026-12-30

### Gallery-style albums, category folder view, and built-in Photo & Video editors

- **Category folders & gallery albums:** **Images**, **Videos**, and **Audio** categories now group files by folder by default, controlled by a new top-right toggle button. **List view** shows standard folder rows; **Grid view** renders gallery-style album cards with live cover previews and item counts for Images & Videos (and folder tiles for Audio).
- **Built-in offline Photo Editor:** Integrated directly into the media viewer and file menus with aspect-ratio & freehand **Crop**, **Rotate / Flip**, live **Brightness / Contrast / Saturation / Warmth** sliders, and freehand **Draw** markup with undo/clear. Always saves cleanly to a new copy.
- **Built-in lossless Video Editor:** Zero-dependency native `MediaExtractor` + `MediaMuxer` editor with live preview, **Start / End trim** sliders, **Mute audio** toggle, and lossless **Rotate** (`0° / 90° / 180° / 270°`), saving to a new MP4 copy.

## [2.7.3](https://github.com/sawaransh/LilacFiles/releases/tag/v2.7.3) · 2026-12-30

### Clean native progress banner, drag bar positioning, Starred/Secure drops, lyrics & theme polish

- **Clean native progress banner:** Rebuilt the delete and transfer banner to match Lilac's minimal Material 3 capsule style (`chip` surface, uniform `24dp` rounding, clean typography, and rounded `6dp` progress bar—no nested badge boxes or harsh outlines).
- **Drag bar & drop outline fixes:** Positioned the drag bar cleanly above the bottom navigation dock with matching pill rounding, inset drop target outlines inside row bounds so left/right borders never clip, enabled dropping into empty space inside a folder, and added **Starred** (star without moving) and **Secure** (copy to Secure without deleting originals) drop destinations.
- **Music player & metadata (#64):** Added smooth crossfade/scale/slide animations when expanding and minimizing lyrics, added **OGG & OPUS** tag/lyrics reading and writing alongside MP3 and FLAC, and polished background media notification controls for lock screen and compact media surfaces.
- **Smooth UI transitions (#66):** Added animated background color and fade transitions when switching themes, and smooth `ChangeBounds` + `Fade` transitions when entering or exiting dual-pane mode.

## [2.7.2](https://github.com/sawaransh/LilacFiles/releases/tag/v2.7.2) · 2026-12-30

### Drag-and-drop move fix, redesigned progress banner and folder picker stability

- **Drag-and-drop moves directly on release:** Hovering dragged files over a folder no longer auto-enters it—instead, the target folder highlights with an accent outline and haptic tick, and releasing moves the dragged items directly into that folder.
- **Redesigned floating progress banner (delete & transfer):** Upgraded the top progress indicator into a rounded capsule card with a tinted icon badge, live status & percentage/count pill, custom rounded progress track, and inline pause/cancel controls for moves and copies.
- **Folder picker stability:** Pressing Back or cancelling Android's folder picker now keeps the **Storage & connected folders** sheet open and allows retrying cleanly, including across process/state restoration.

## [2.7.1](https://github.com/sawaransh/LilacFiles/releases/tag/v2.7.1) · 2026-12-30

- Hold a selected file to drag the whole selection. Hover over folders, tabs, Up or Locations to navigate, then drop to copy or move.
- Browse connected folders in Lilac’s Android picker. Search, sort, select multiple files or save to writable folders without staging local copies.
- Connect folder opens Android DocumentsUI even with Lilac’s override enabled. The override is restored on return.

## [2.7.0](https://github.com/sawaransh/LilacFiles/releases/tag/v2.7.0) · 2026-12-30

- Jump to starred folders from Copy to and Move to. (#85)
- Hold a selection still for an extra 350 ms to drag it onto a folder. Choose Copy or Move after dropping. Slide sooner for fast range selection. Drag files into compatible browser upload areas in split screen. (#86)
- Open Now playing → Sync lyrics to edit local lyrics, seek, stamp lines and fine-tune timestamps by 50 ms. Save a matching .lrc file without changing the audio. (#87)

## [2.6.5](https://github.com/sawaransh/LilacFiles/releases/tag/v2.6.5) · 2026-12-29

- Find GitHub Sponsors, Buy Me a Coffee and UPI together in Settings → Support.
- Scan the UPI code or copy the payment ID from the redesigned donation card.
- The auto-update setting now explains that direct GitHub downloads bypass app repository checks.

## [2.6.4](https://github.com/sawaransh/LilacFiles/releases/tag/v2.6.4) · 2026-12-29

- Scroll back through large folders with fewer blank thumbnails. Lilac keeps small previews ready while sharper images load and retries skipped requests for visible files.
- Copied and moved files now update Android’s media index, including images inside nested folders. (#83)
- Tap **Open folder** after copying or moving files to jump to the destination, even when Lilac renamed the file to avoid a conflict. (#84)

## [2.6.3](https://github.com/sawaransh/LilacFiles/releases/tag/v2.6.3) · 2026-12-29

- Return from an external player to the same spot in Audio. Category lists stay visible while Lilac checks for changes in the background.
- Reuse file details, album artwork and media previews when scrolling back through large folders. The temporary preview cache is bounded and built only while browsing.
- Toolbox now shows one grid with shorter cards. Open Network & sharing directly, or find exact duplicates and similar photos in Storage cleaner.
- Photo scans now share Folder comparison’s storage switcher and breadcrumbs, with folder filtering and a split layout in landscape.

## [2.6.2](https://github.com/sawaransh/LilacFiles/releases/tag/v2.6.2) · 2026-12-28

- Failed downloads now clear cached release details so **Check now** retrieves a fresh update.
- Update checks distinguish a stale version, unreadable APK and signing key mismatch. The updater verifies all signing certificates regardless of their order.
- Includes the faster Home startup and large-folder navigation fixes from v2.6.1.

## [2.6.1](https://github.com/sawaransh/LilacFiles/releases/tag/v2.6.1) · 2026-12-28

- Home opens faster by checking storage and saved folders in the background. Indexing and bin cleanup wait until the first frame is drawn.
- Home can restore a preview while rebuilding a missing or damaged cache.
- Returning from a viewer keeps your scroll position and thumbnails in large folders. Lilac checks for changes in the background, including in split view.

## [2.6.0](https://github.com/sawaransh/LilacFiles/releases/tag/v2.6.0) · 2026-12-28

- Open PPTX, XLSX and DOCX directly in Lilac Office. Pinch to zoom and use the animated controls to move between slides or worksheets.
- PowerPoint previews show positioned text, shapes, backgrounds, tables and embedded images. Excel previews show named sheets, cell styling, merged ranges and cached values. Word previews show headings, styled text, pictures and tables.
- Rendering runs locally. Complex charts, SmartArt, custom fonts and exact pagination can differ from Microsoft Office. Use **Open with** for full fidelity. Document conversions still export text and cached values.

## [2.5.20](https://github.com/sawaransh/LilacFiles/releases/tag/v2.5.20) · 2026-12-27

- Choose **View document** from a file’s menu to read Office and OpenDocument text. Move between slides and XLSX sheets with animated controls.
- **Convert** saves new files beside the original. Export document text to PDF or TXT, XLSX worksheets to CSV, images to JPEG, PNG, WebP or PDF, and PDF pages to PNG.
- Copy compatible video and AAC tracks into MP4 or extract AAC audio to M4A. Use **Open with** for other codecs or full document formatting.
- Scroll the last Browse row above the quick actions button.

## [2.5.19](https://github.com/sawaransh/LilacFiles/releases/tag/v2.5.19) · 2026-12-27

### Instant cold-start Home hydration, home screen shortcuts, PT-BR localization and folder picker fix

- **Instant cold-start Home hydration (#79):** Persist a compact (`<1 KB`) Home summary snapshot in internal app storage so storage usage, category totals, and recent files hydrate synchronously on frame 1 without waiting for `SearchIndex` deserialization or Android FUSE directory walks. Optimized `SearchIndex.read`, replaced `File.listFiles()` stat bursts in `quickPreview` with bounded NIO attribute reads, and moved `JobScheduler` Bin sync off the UI thread.
- **Pin files & folders to Android home screen (#76):** Added **Add to home screen** in single and batch selection menus with adaptive themed icons, direct launch routing to pinned folders and files, and automatic shortcut relocation on rename or move.
- **Brazilian Portuguese (`pt-BR`) support (#77):** Added **Português (Brasil)** in **Settings → General → Language** and Android per-app language settings with full PT-BR translations.
- **Folder picker storage switcher (#78):** Separated storage volume selector pills onto their own row above the selected storage’s folder breadcrumb trail so connected drives never look nested inside one another.

## [2.5.1](https://github.com/sawaransh/LilacFiles/releases/tag/v2.5.1) · 2026-12-25

### Languages, App Manager polish and picture-in-picture

- **Multilingual support:** Lilac Files follows your phone language by default, with an optional in-app selector under **Settings → General → Language**. English, Hindi, Spanish, French and German are included, with locale-aware dates and numbers.
- **App Manager:** Aligned spacing, grouped rows, typography, empty state and detail layout with the rest of Lilac.
- **Picture-in-picture:** Improved video picture-in-picture handling.

## [2.5.0](https://github.com/sawaransh/LilacFiles/releases/tag/v2.5.0) · 2026-12-25

### Cohesive workspaces, searchable Settings, accent themes and bug fixes

- **Full-screen workspaces:** Rebuilt **App Manager** (instant search, Installed/System tabs, Name/Size sort, app icons, in-page details), **Network & sharing** (unified Wi-Fi Share, FTP Server, and saved Remote FTP/WebDAV connections with breadcrumb navigation), **Folder comparison** (filter tabs, sync actions, in-page text diff), and **Markdown / EPUB / CBZ / 3D** readers so nothing relies on stacked popup sheets.
- **Cleaner menus & unified search:** Integrated document text & custom date search directly into Search, moved file-header verification into **Details**, and merged ZIP / TAR.GZ / Encrypted `.lzip` creation into one **Create archive** sheet.
- **Reorganized Settings with search:** Grouped Settings into **Appearance & Layout**, **Files & Browsing**, **Privacy, Sync & Tools**, and **About**, added an instant **Search settings…** bar at the top, and replaced **Advanced** mock install buttons with clean enable/disable switches.
- **Themes, folders, stars & deletion (#50):** Added 8 accent colour palettes in **Look & Feel**, 16 preset folder icon designs, custom ordering for **Starred** items on Home, and a **Delete permanently (skip Bin)** toggle in the delete confirmation dialog and Settings.
- **Fixes (#45, #46, #47, #48, #49):** Fixed instant cold-start Home hydration from the cached index (#49), white background flash during predictive back (#45), landscape side-panel inset layout (#46), leftmost grid multi-select swipe (#47), and Batch Rename keystroke flicker & mode transitions (#48).

## [2.4.9](https://github.com/sawaransh/LilacFiles/releases/tag/v2.4.9) · 2026-12-24

### Folder comparison, tap-to-open fix and external encrypted files

- **Folder Comparison (all 7 built-in modules now live in Settings → Advanced):** Compare two folders by relative path, size, and SHA-256; copy missing files either way in one tap; inspect line-by-line text diffs. Automatically uses your dual-pane folders when split view is open.
- **Tapping icons opens items:** Removed accidental tap-to-select on folder icons and media preview thumbnails across the app. Long-press and range-drag select as expected; tapping anywhere toggles selection once already in selection mode.
- **External encrypted files:** Tapping `.lzip` encrypted archives or password-protected PDFs directly from WhatsApp or other apps now detects the file and prompts for the password instead of showing *"No built-in preview"*.

## [2.4.8](https://github.com/sawaransh/LilacFiles/releases/tag/v2.4.8) · 2026-12-24

### Password-protected PDFs, encrypted archives, new viewers, PiP and editor upgrades

- **Password-protected PDFs:** Prompts for a password and unlocks encrypted PDFs natively on Android 15+ (API 35+).
- **Encrypted archives (`.lzip`):** Create and extract AES-256-GCM + PBKDF2WithHmacSHA256 password-protected archives.
- **New built-in viewers:** Rendered Markdown (`.md`), EPUB reader with chapter navigation, comic archive reader (`.cbz`), OpenDocument preview (`.odt`/`.ods`/`.odp`), and interactive 3D wireframe viewer (`.obj`/`.stl`).
- **Video Picture-in-Picture:** Added **PiP** button to the built-in video player with dynamic aspect ratio.
- **Code / text editor:** Added **Find & replace all**, **Format JSON**, and offline **Live preview (Markdown / HTML)**.

## [2.4.7](https://github.com/sawaransh/LilacFiles/releases/tag/v2.4.7) · 2026-12-24

### Smart Search, PDF Toolbox, Media Studio and App Manager

- **Smart Search:** On-device content search across text, code, and Office documents (`.docx`/`.xlsx`/`.pptx`) with snippets, custom `YYYY-MM-DD` date ranges, and magic-byte **Detect true file type**.
- **PDF Toolbox:** Images to PDF, PDF to PNG images, merge PDFs, split or reorder pages, diagonal watermarks & page numbers, and handwritten signature stamping.
- **Media Studio:** Music sleep timer, built-in `Equalizer` with presets & band sliders, and image format conversion (PNG / JPEG / WebP), rotate, flip, and resize.
- **App Manager:** Installed apps explorer (user & system), package details, APK extraction (including split APKs into `Downloads/Lilac APKs/`), launch, and Android app info.
- **Settings → Advanced:** Fixed grouped corner rounding on **Memory & Storage** / **Advanced** and aligned module cards with Lilac's Material surface schema.

## [2.4.6](https://github.com/sawaransh/LilacFiles/releases/tag/v2.4.6) · 2026-12-24

### Modular Advanced features, wireless sharing and TAR archives

- Added **Settings → Advanced** with optional built-in modules you can enable or remove so Lilac stays lightweight and F-Droid-clean.
- **Lilac Connect:** HTTP browser-based file sharing (token-protected URL, Range streaming, optional uploads), pure-Java QR code transfers, passive-mode FTP server, FTP client, WebDAV client, local peer discovery (`NsdManager`), and Quick Settings tiles (**Wi-Fi Share** and **FTP Server**).
- **Extended Archives:** Browse, extract, and create `.tar`, `.tgz`, and `.tar.gz` archives with GNU LongLink support and traversal protection.
- Zero new external runtime dependencies added. SFTP, SMB / Windows drives, and NTFS USB remain noted as future companion add-on modules.

## [2.4.5](https://github.com/sawaransh/LilacFiles/releases/tag/v2.4.5) · 2026-12-24

### Arrange storage shortcuts together

- Drag SD cards and USB drives above or below connected folders such as Termux in **Storage & connected folders**, the sidebar and Locations. Internal storage stays first.
- Pinned drives keep their place across restarts and reconnections. You can also move them while disconnected.
- Hold and release without dragging to edit a shortcut’s name and icon.

## [2.4.4](https://github.com/sawaransh/LilacFiles/releases/tag/v2.4.4) · 2026-12-24

### Smoother connected folder navigation

- Edit a sidebar shortcut over the open folder. Saving or closing the editor keeps your search and scroll position.
- Switch connected folders without returning to Home. The current list stays visible until the next folder loads.
- Reorder shortcuts without redrawing the entire Home screen.
- Fixed an empty list that could appear when switching back before the first folder finished loading.

## [2.4.3](https://github.com/sawaransh/LilacFiles/releases/tag/v2.4.3) · 2026-12-24

### Sidebar shortcuts

- Hold a connected folder and release without dragging to edit its name and icon. In landscape, the editor opens from the right.
- Hold and drag to reorder folders. Only the shortcut you’re holding is highlighted, and cancelling a drag restores the previous selection.

## [2.4.2](https://github.com/sawaransh/LilacFiles/releases/tag/v2.4.2) · 2026-12-24

### Connected folders

- Hold a connected folder in the sidebar to expand the panel and drag the selected folder into place. The order is saved across restarts and shared with Home, Locations and Manage storage.
- Choose a field and direction in **Search this folder**. Sort by name, date modified, size or file type without losing your search.

### Media fixes

- Animated GIFs now play in the image viewer and connected folder previews.
- Videos keep their position and play or pause state when the screen rotates.
- Tapping synced lyrics clears the previous highlight. [#41](https://github.com/sawaransh/LilacFiles/issues/41)
- Removed the full-width strip behind photo and video controls in light and dark themes. [#42](https://github.com/sawaransh/LilacFiles/issues/42)

## [2.4.1](https://github.com/sawaransh/LilacFiles/releases/tag/v2.4.1) · 2026-12-24

### Search and sorting

- Tap the sort label below the search bar to sort by name, modified date, size or file extension in either direction. Search remembers your choice separately from folder browsing. [#37](https://github.com/sawaransh/LilacFiles/issues/37)
- Tap multiple file types to combine them. Tap a selected type again to remove it, or choose **All** to clear the type selection.
- Filter by modification date, minimum size and whether to include subfolders. Apply or clear these filters without losing your query or selected types.
- See the parent folder in list results to tell files with the same name apart.

## [2.4.0](https://github.com/sawaransh/LilacFiles/releases/tag/v2.4.0) · 2026-12-24

### Full-width previews and clearer file icons

- Media previews fill the width of each grid card in portrait and landscape. Lilac loads sharper thumbnails as you enlarge the grid, with a wider layout for videos. [#30](https://github.com/sawaransh/LilacFiles/issues/30)
- Pinch to resize Termux and other connected folder grids. They share the column setting with local folders.
- Local APKs show their own app icons when available. A neutral Android icon replaces the Lilac logo when an icon cannot be loaded.
- Distinct icons help identify plain text, web files, source code, documents and configuration files.
- Each storage row on Home has its own full-width tap highlight.
- Returning from lyrics restores album art at full brightness.

## [2.3.9](https://github.com/sawaransh/LilacFiles/releases/tag/v2.3.9) · 2026-12-24

See embedded album covers while browsing audio files, viewing recent files or reviewing duplicates. Covers load locally and follow **Show thumbnails**. Tracks without artwork keep the music icon. [#31](https://github.com/sawaransh/LilacFiles/issues/31)

## [2.3.8](https://github.com/sawaransh/LilacFiles/releases/tag/v2.3.8) · 2026-12-24

Music remembers repeat off, folder or track. Video remembers its own loop setting. In the music player, open **Player options** to align lyrics left, center or right and preview font sizes from 14 to 36 sp. [#29](https://github.com/sawaransh/LilacFiles/issues/29)

## [2.3.7](https://github.com/sawaransh/LilacFiles/releases/tag/v2.3.7) · 2026-12-24

Tapping Internal storage on Home now highlights only that section. Each SD card and USB drive has its own ripple. [#27](https://github.com/sawaransh/LilacFiles/issues/27)

## [2.3.6](https://github.com/sawaransh/LilacFiles/releases/tag/v2.3.6) · 2026-12-24

Termux shortcuts now use a `>_` terminal icon by default. Folders inside Termux and other connected locations use the same folder icon as internal storage in both list and grid views. Custom shortcut icons are preserved. [#32](https://github.com/sawaransh/LilacFiles/issues/32)

## [2.3.5](https://github.com/sawaransh/LilacFiles/releases/tag/v2.3.5) · 2026-12-23

Move files and folders directly between internal storage, SD cards and USB drives. Lilac checks the copy before removing originals. Undo works while both drives are connected. Read-only drives still offer Copy. [#33](https://github.com/sawaransh/LilacFiles/issues/33)

## [2.3.4](https://github.com/sawaransh/LilacFiles/releases/tag/v2.3.4) · 2026-12-23

### Shortcuts, drive usage and startup

- Hold a shortcut or tap the pencil in **Home → Storage** to change its label and icon. Terminal and USB icons are included. The original folder or drive keeps its name. [#26](https://github.com/sawaransh/LilacFiles/issues/26)
- Check used and total space for mounted SD cards and USB drives inside the Home storage card. Tap a drive to browse it. [#27](https://github.com/sawaransh/LilacFiles/issues/27)
- Choose **Settings → General → Start page** to open a page, a connected folder or a specific path on launch. If a saved drive is disconnected, Lilac opens Home and keeps your choice. [#28](https://github.com/sawaransh/LilacFiles/issues/28)

## [2.3.3](https://github.com/sawaransh/LilacFiles/releases/tag/v2.3.3) · 2026-12-23

### Landscape browsing

- **Settings → Behaviour → Landscape** now has separate switches for **Split folder tree** and **Dual panel in wide landscape windows**. The tree is on by default for single-folder browsing. Turn both off for one file list across the available space on internal storage and SD cards. [#25](https://github.com/sawaransh/LilacFiles/issues/25)
- Only folders with visible subfolders show an expand arrow. Lilac checks visible rows in the background and skips hidden folders unless you have enabled them.
- **Settings** scrolls with the other sidebar tools. File, selection, player, connected folder and text editor menus slide in from the side in landscape.

## [2.3.2](https://github.com/sawaransh/LilacFiles/releases/tag/v2.3.2) · 2026-12-23

### Selection details, media editing and navigation

- Select files or folders and open **More → Details** for the combined size, exact byte count and item counts. Lilac counts nested selections once and flags incomplete totals. [#22](https://github.com/sawaransh/LilacFiles/issues/22)
- The seek time now appears above the playback controls. **Edit a copy** lists apps that advertise support for the photo or video type. Use **Share to another app** for editors that accept imports. [#23](https://github.com/sawaransh/LilacFiles/issues/23)
- The fixed bottom bar now matches the sidebar and rounds the inside corner where they meet. Both AMOLED themes use a softer highlight for the active item. [#24](https://github.com/sawaransh/LilacFiles/issues/24)

## [2.3.1](https://github.com/sawaransh/LilacFiles/releases/tag/v2.3.1) · 2026-12-23

### External players and the text editor

- Choose a player in **Settings → Default apps → Videos**. Lilac now sends the same read-only address when you reopen a local file at the same path, so compatible players can match it to saved bookmarks. **Share** still uses a separate temporary link. [#11](https://github.com/sawaransh/LilacFiles/issues/11)
- Rapid video skips now combine into one seek. Playback speed after a jump still depends on the file and device decoder.
- Choose **More → Full screen** in the text editor to hide the toolbars. Press Back to return to editing without losing changes.

### AMOLED and Settings

- Neutral photo, video and music controls replace tinted media buttons in both AMOLED themes. The tinted strip behind the viewer controls is gone. [#19](https://github.com/sawaransh/LilacFiles/issues/19)
- Settings fills the portrait screen and keeps the sidebar available in landscape. Both AMOLED modes use a black Settings background. [#20](https://github.com/sawaransh/LilacFiles/issues/20)

### Folder refresh

- Refresh keeps your visible file and scroll offset in lists and grids. Split panes remember their positions independently. Connected folders use the provider’s document ID to keep your place. [#21](https://github.com/sawaransh/LilacFiles/issues/21)

## [2.3.0](https://github.com/sawaransh/LilacFiles/releases/tag/v2.3.0) · 2026-12-23

### Browse with a folder tree

In single-pane landscape, expand a branch with its arrow to see subfolders while keeping the current files in view. Tap a folder name to open it on the right. In list view, drag a file’s icon onto a folder name in the tree to choose a transfer.

If two folders open side by side, tap the split icon to return to the tree. To start there every time, turn off **Settings → Behaviour → Dual panel in wide landscape windows**.

### Settings beside the sidebar

Landscape Settings slides in from the right and fills the space beside the Home panel. You can collapse the sidebar or jump straight to a different location while Settings is open.

## [2.2.0](https://github.com/sawaransh/LilacFiles/releases/tag/v2.2.0) · 2026-12-23

### A Home panel for wider screens

On landscape phones, tablets and desktop windows, jump between storage, shortcuts and categories while keeping your folders in view. Tap the chevron to collapse the panel to icons or expand it again. Lilac remembers your choice. Short landscape windows use a single toolbar to leave more room for files. [#18](https://github.com/sawaransh/LilacFiles/issues/18)

### SD cards, USB drives and Termux

- Open **Home → Storage** to browse drives mounted by Android. Star a drive to keep its shortcut when disconnected. You can also enter its path in **Browse → More → Go to folder**.
- Search the current drive, copy between drives and restore items from Bin on their original drive. Reconnect the drive to see its Bin items again.
- To pin a Termux directory, choose **Home → Storage → Connect Termux folder → Choose folder**. Open **Termux** in Android’s picker, select the folder and tap **Use this folder**. [#17](https://github.com/sawaransh/LilacFiles/issues/17)

## [2.1.2](https://github.com/sawaransh/LilacFiles/releases/tag/v2.1.2) · 2026-12-23

- Fixed the white strip behind the status and navigation bars in Storage cleaner. Exact duplicates, Duplicate photos and Similar photos now use the active theme all the way to the screen edges, including during folder selection and review. [#16](https://github.com/sawaransh/LilacFiles/issues/16)

## [2.1.1](https://github.com/sawaransh/LilacFiles/releases/tag/v2.1.1) · 2026-12-23

### Lilac Video

- Tap the gear during playback to customize gestures without leaving the video. Disable all gestures or choose which swipes and double taps to keep.
- Set a 5, 10, 15 or 30 second double-tap skip, adjust swipe distance and swap brightness and volume sides. Choose how long controls stay visible, including **Never** for auto-hide.

### Documents

- Open Office and OpenDocument files with a compatible viewer. If one is unavailable, Lilac explains what happened and offers a text preview for DOCX, XLSX and PPTX. Choose a preferred viewer in **Settings → Default apps → Office documents**.
- Use **Extract and open** inside a ZIP to save a copy beside the archive and open it with the same settings. Shared documents use read-only access.

## [2.1.0](https://github.com/sawaransh/LilacFiles/releases/tag/v2.1.0) · 2026-12-23

- Choose preferred viewers for six file types in **Settings → Default apps**. Customize video gestures and choose fast or precise seeking.
- Let local transfers and photo scans continue when switching apps. Pause, resume or cancel transfers from Lilac or the progress notification.
- Drag the fast scroll handle through large folders and search results to preview filenames and jump to a position.
- Find exact photo copies separately from similar shots, prioritize camera originals, sort groups by potential savings and undo the last batch. Starred files stay protected.

## [2.0.0](https://github.com/sawaransh/LilacFiles/releases/tag/v2.0.0) · 2026-12-22

- Customize Home in Settings. Reorder sections, choose shortcuts and categories, show Starred and preview the full layout.
- Open internal storage and categories with smoother transitions in both directions. Categories reuse a recent file index when available.
- Expand Search into a floating field with shortcuts for recent files, PDFs and large files.
- Restore the soft fade behind floating navigation and remove the light rim on round launcher icons.

## [1.19.0](https://github.com/sawaransh/LilacFiles/releases/tag/v1.19.0) · 2026-12-22

- Edit UTF-8 documents full screen with Find, undo, redo, word wrap and Save a copy. Lilac checks for external changes before replacing a file.
- Open images, videos, text, PDFs, ZIP files and Office text previews from other apps.
- Choose Home shortcuts visually, review storage usage and find navigation and behaviour preferences in smaller groups.
- Configure biometric unlock and the device screen lock fallback in Privacy & Security.

## [1.18.0](https://github.com/sawaransh/LilacFiles/releases/tag/v1.18.0) · 2026-12-22

- Choose a floating or fixed bottom bar in Settings → Navigation bars. The choice applies to tabs, Browse tools and selection actions.
- Home shows used, free and total internal storage above categories, shortcuts and recent files. Tap the folder icon to open Locations.

## [1.17.3](https://github.com/sawaransh/LilacFiles/releases/tag/v1.17.3) · 2026-12-22

Android version code 28.

- Show the Recent files selection count in a fixed top banner without shifting the list (#9).
- Keep list or grid view across folders while remembering each folder’s sort order separately (#10).

## [1.17.2](https://github.com/sawaransh/LilacFiles/releases/tag/v1.17.2) · 2026-12-21

Android version code 27.

- Open audio from WhatsApp in a separate task. Back returns to the sending app while music continues playing (#7).
- Long-press a recent file on Home to select it and use the floating bar. Select all applies to the displayed recent files (#8).

## [1.17.1](https://github.com/sawaransh/LilacFiles/releases/tag/v1.17.1) · 2026-12-21

Android version code 26.

- Open audio attachments directly from WhatsApp and other Android apps with temporary read access.
- Play local music while browsing, with a mini-player, Android media notification and lock-screen controls.
- Follow synced lyrics from nearby LRC files or timed embedded text. Tap to seek, scroll ahead and see translations together.
- Swipe between tracks in the same folder. Album colours tint the player, with a Lilac record sleeve for missing artwork.
- Optionally look up missing lyrics through LRCLIB and album artwork through MusicBrainz and Cover Art Archive. Online matching starts off.
- Edit titles, artists, albums, lyrics and artwork in supported MP3 and FLAC files.

## [1.16.0](https://github.com/sawaransh/LilacFiles/releases/tag/v1.16.0) · 2026-12-21

Android version code 23.

- Copy multiple paths to one line, individually quoted for shell commands (#1).
- View embedded album artwork and read embedded MP3 and FLAC lyrics during playback (#2).
- Choose pure black AMOLED or AMOLED with monochrome controls in Look & Feel (#3).
- Find Exact duplicates in Storage cleaner and folder menus. Removed the redundant sidebar shortcut (#4).
- Pick folders and exclude subfolders before comparing similar photos. Review matches across all checked folders (#5).
- **Bin items now expire after 30 days by default.** Each item has a separate timer. For older items, Lilac uses the date of the Bin folder it created for that item. Change automatic cleanup in Memory & Storage. Empty bin asks for confirmation before permanently deleting the listed items (#6).

## [1.15.3](https://github.com/sawaransh/LilacFiles/releases/tag/v1.15.3) · 2026-12-18

Android version code 22.

- Pick one photo to keep with a long press or from the full-screen preview. Mark extras across matching groups by pixel count, modification date or file size. Bulk marking respects stars and manual choices.
- Unmark individual photos during review. Newly discovered matches stay unmarked.
- Animate the floating bar’s width, shared icons and indicator together when switching to Browse. Reordered tools pass around each other.

## [1.15.2](https://github.com/sawaransh/LilacFiles/releases/tag/v1.15.2) · 2026-12-17

Android version code 21.

- Find Feedback beside Support in Settings. Draft a suggestion or report a bug, browse existing issues and review the details on GitHub before posting.
- Keep separate drafts during the session. Copy a draft if you need to finish it later.

## [1.15.1](https://github.com/sawaransh/LilacFiles/releases/tag/v1.15.1) · 2026-12-17

Android version code 20.

- Open your preferred UPI app directly from Settings → Support Lilac Files.
- Scan the offline QR code or copy the UPI ID.
- Choose Buy Me a Coffee as an alternative.

## [1.15.0](https://github.com/sawaransh/LilacFiles/releases/tag/v1.15.0) · 2026-12-17

Android version code 19.

- Preview numbered names, text replacements, prefixes and suffixes. Check conflicts before renaming and undo the last batch.
- Tag local files and folders individually or in groups. Find them from File tags or search with `tag:work`.
- Customize folders with eight icon choices and eight color options. Tags and styles follow moves, renames and Bin restores in Lilac.
- Read installed release highlights in About, control update prompts and opt into automatic verified APK downloads. Android confirms installation.
- Find support options beneath the Settings logo. UPI collection is pending activation.

## [1.14.0](https://github.com/sawaransh/LilacFiles/releases/tag/v1.14.0) · 2026-12-17

Android version code 18.

- Start comparing similar photos as soon as a verified match is available. Swipe between full-screen previews, mark individual photos and move them to the Bin while scanning continues.
- Show an animated top banner for every deletion, including live progress and counts for batches. Keep the remaining files in view as they move into place.
- Pinch a grid to change its density. Lilac remembers separate layouts for gallery and file grids.
- Add predictive back motion on Android 14 and later, responsive section swipes, press feedback, smoother layout changes and faster sheet dismissal.
- Show total file sizes on the Home category cards and improve the contrast behind the floating dock.

## [1.13.0](https://github.com/sawaransh/LilacFiles/releases/tag/v1.13.0) · 2026-12-17

Android version code 17. Includes the planned 1.12 search improvements.

- Share a local metadata index across Home, search and cleanup. Filter by file type, size, date, extension or folder.
- Review large files, old downloads, installers and empty files from Home. Compare similar photos on device and choose what to keep.
- Keep the photo viewer open after a successful move to the Bin and show animated confirmation at the top.
- Pin supported cloud folders to Home and browse them with breadcrumbs, search, sorting, list and grid layouts.

## [1.11.0](https://github.com/sawaransh/LilacFiles/releases/tag/v1.11.0) · 2026-12-17

Android version code 15.

- Search exact duplicates by filename or folder and compare groups ranked by potential space savings.
- Choose copies manually or keep the oldest or newest in each group. Review all marked files before moving them to the Bin.
- Recheck both copies before each move and skip pairs that fail verification.

## [1.10.0](https://github.com/sawaransh/LilacFiles/releases/tag/v1.10.0) · 2026-12-17

Android version code 14.

- Stream large folder listings and limit queued thumbnail work to reduce memory pressure.
- Keep the media viewer open when expanding All file actions.
- Download and verify signed GitHub updates in Settings. Android asks for installation approval.
- Balance message spacing above the dock and center the launcher and APK artwork.
- Add Search to the default Browse tools with New in the center and Bin last. Existing custom layouts are preserved.

## [1.9.0](https://github.com/sawaransh/LilacFiles/releases/tag/v1.9.0) · 2026-12-17

Android version code 13.

- The floating bar slides away on downward scroll and returns on reverse scroll. Selection keeps the bar visible.
- Hold and drag across tiles or rows to select a range. Drag back to shrink it, or hold near an edge to scroll. Thumbnails shrink into a tinted frame with an animated check.
- The flower and name now lead the Home header. Swipe left across the header or tap the flower to open Locations.

## 1.8.1 · 2026-12-17

Android version code 12.

- Deleting updates the visible rows in place and keeps thumbnails, scroll position and the floating dock.
- A thin progress bar appears at the top during deletion. The result appears above the dock.
- Batched Bin records preserve restore paths. Deletion continues across rotation and reports partial failures.

## 1.8.0 · 2026-12-17

Android version code 11.

- Grouped Browse controls into tonal Material buttons and simplified the folder path. The tab strip appears when multiple tabs are open.
- Replaced the file clipboard and Tasks with direct destination picking for Copy and Move. Undo remains in More.
- Retired Workspace. Use Settings → Data & Backup to recover previous files and the previous Bin separately before uninstalling. Shared storage browsing requires All files access.
- Added folder selection for Drive backups, restores, imports, Secure exports and ZIP extraction.

## [1.7.0](https://github.com/sawaransh/LilacFiles/releases/tag/v1.7.0) · 2026-12-17

Android version code 10. This release includes the 1.5.1 and 1.6.0 changes below.

- Added manual GitHub release checks and an optional launch check. The internet permission supports these checks. No APK downloads or installs happen automatically.
- Added Workspace ZIP backup, restore and multi-file import through Android’s document picker, including Google Drive.
- Added drag handles and switches to both navigation editors.
- Added PDF page scrubbing, page jumps, last-page memory and reading inside ZIP archives.
- Added ZIP destination choices and automatic navigation to created archives and extracted folders.

## 1.6.0 · 2026-12-17

Android version code 9.

- Swipes change app sections. Home opens Locations on a right swipe in the default order. Browse has an Up button and tap-only folder tabs.
- Selection actions animate inside the floating bar in the gallery, Starred and Bin.
- APK taps open the Android installer. Package details remain available in the file menu.
- Rounded the four petals and balanced their spacing and shading.

## 1.5.1 · 2026-12-17

Android version code 8.

- Restored the round flower gauge with the storage percentage in the center.
- Kept Home scroll position, category counts and recent files when switching sections. A background scan tracks only the six newest files.
- Kept the Browse dock in place during selection and added Move to the selection header.
- Adjusted sheet blur and dimming for devices with and without Android window blur.

## [1.5.0](https://github.com/sawaransh/LilacFiles/releases/tag/v1.5.0) · 2026-12-16

Android version code 7.

- Introduced the four-petal Lilac Files mark and a softer default palette for both themes.
- Made the navigation capsule follow drags and show only the active label by default.
- Added a floating six-icon Browse bar with Home, Copy, New, Select all, Bin and More. The new layout resets the old five Browse shortcuts. Customize it in Settings → Navigation bars.
- Kept settings in one sheet with animated subpages and scroll position restoration.

## [1.4.0](https://github.com/sawaransh/LilacFiles/releases/tag/v1.4.0) · 2026-12-16

First GitHub release. Android version code 6.

- Slide across Home, Browse, Secure, Starred and Bin. Browse puts New in the center and Select all within reach.
- Customize both bars in Settings and preview theme changes without restarting the opening animation.
- Select files and switch layouts without rescanning the folder.
- View photos with pinch zoom and play videos with gesture seeking, brightness, volume and speed controls.
- Keep Gradle builds, standalone APKs and the About screen on the same version.

Existing installations signed with the Lilac Files 1.4 key can update in place.
