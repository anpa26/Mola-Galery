<p align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="Mola Galery" width="96" />
</p>

<h3 align="center">Mola Galery</h3>

<div align="center">

  [![Version](https://img.shields.io/badge/version-1.3-blue.svg)](app/build.gradle.kts)
  [![License](https://img.shields.io/badge/license-GPL--3.0-green.svg)](LICENSE)
  [![Platform](https://img.shields.io/badge/platform-Android-orange.svg)](#key-features)

</div>

---

<p align="center">Mola Galery is a fast Android gallery for photos and videos, built around refractive liquid glass. Browse, organize, view, edit, and protect your media in a clean dark or light interface, all on your device.</p>

---

## About the Project

Mola Galery puts a complete gallery experience in one app: a fast library grid, automatic collections, search, a full-screen photo and video viewer, photo and video editors, wallpaper tools, and optional on-device AI. There is no account and no cloud service. Your media is never uploaded; the internet is only used to download optional AI models and check for app updates.

## Key Features

### Library and Collections

- **Library**: Gapless photo and video grid with pinch to change columns (3 to 8), a liquid glass fast scrollbar, sorting by date added or taken, and filters for favorites, edited items, camera photos, items not in an album, media type, and date.
- **Select**: Tap or drag across items to select many at once, with edge auto-scroll, Select All, share, and delete.
- **Collections**: Memories, Pinned, Albums, People & Pets, Featured Photos, Recent Days, Trips, Shared Albums, Wallpaper Suggestions, and Utilities, with collapsible sections, card sizes, Reorder, Edit Pinned, and Create Album.
- **People & Pets**: On-device detection of real people and animals. Anime, illustrations, plush, statues, and screenshots are kept out. Name a person from the viewer and Mola groups their photos; remove media from People, Pets, or a named group without deleting the file.
- **Featured and Wallpaper Suggestions**: Photos ranked by aesthetic score, sharpness, and exposure; wallpaper picks also consider portrait ratio, calm space for the clock, and face position.
- **Utilities**: Hidden, Map, Recently Deleted, Duplicates, Damaged Files, and Low Quality Media. Remove items from Duplicates, Damaged Files, or Low Quality Media permanently while keeping them in your library.
- **Search**: Find media by file or album name, date, place, and text inside the image, with separate Photos and Collections results. Indonesian and English date words work, such as "desember 2024", "senin", or "kemarin".
- **Live Updates**: New photos and videos appear automatically, and visible thumbnails are cached in memory and on disk so scrolling and tab switching stay smooth without reloading.

### Viewer and Video

- **Photo Viewer**: Swipe between items, pinch zoom up to 15x anchored to your fingers, pan, thumbnail strip, slideshow, share, favorite, info, edit, and delete. Zoom tiles decode progressively in parallel from the original photo, so small text stays sharp with no seams or waiting for every tile.
- **Info and Actions**: Date, file name, album, format, dimensions, size, and location with a map. Adjust the date and time, copy, duplicate, extract text, hide, add to an album, or set as wallpaper from the menu.
- **Extract Text**: Read Latin text from a photo offline and copy it to the clipboard.
- **Ultra HDR**: Ultra HDR photos show full HDR brightness and color on supported Android 14 devices, while ordinary photos keep normal brightness.
- **Video Player**: Liquid glass controls with seek, play/pause, mute, autoplay, and loop. Dolby Vision and HDR video play as HDR where supported, high frame-rate video follows its original frame rate, and playback uses your display's highest refresh rate.

### Editing and AI

- **Photo Editor**: Adjust (brightness, contrast, saturation, exposure, highlights, shadows, warmth, tint, sharpness, vignette, bokeh), filters with intensity, and crop with aspect ratios, straighten, perspective, flip, and rotate. Copy and paste edits, undo/redo, and save as a copy; the original is never overwritten.
- **AI Enhance**: Upscale and sharpen photos 2x or 4x with a denoise slider and hold-to-compare before/after.
- **Magic Eraser**: Paint over objects, people, text, or blemishes to remove them, with brush size, undo/redo, and clear.
- **AI Stabilize**: Reduce camera shake in video with strength and quality controls; audio, resolution, and frame rate are kept.
- **Optional Models**: AI models are not bundled. Download only what you use from hidden settings: Mola Indexing Feature for People & Pets, Featured, search, and text; Mola Enhance Feature, Mola Eraser Feature, and Mola Stabilizer Feature in Light to Smart/Ultra tiers. Downloads show progress, can pause and resume, and each tier can be deleted on its own. Everything runs on your device.

### Wallpaper, Privacy, and Security

- **Wallpaper**: Set a photo on the Home or Lock Screen, a video as a looping or play-once live wallpaper, or a photo live wallpaper with optional Gyro and Panorama Parallax.
- **Hide and Delete**: Hide items from every list, restore them from Hidden, and recover deleted media from Recently Deleted before deleting permanently.
- **Mola Code**: A 6-digit code can guard app start, Hidden, and Recently Deleted. Optionally encrypt newly hidden and deleted files with AES-256-GCM so only the code can open them.
- **Mola Advance Security**: Block screenshots and screen recording, auto-lock after leaving the app, and take an intruder photo after wrong code attempts, viewable only after your code and device unlock.
- **Profile and Appearance**: Edit your profile name and photo; your face is matched in People & Pets and Memories. Choose Light, Dark, or System theme, pick from bundled fonts or import your own, and toggle full HDR, zoom to fill, featured content, autoplay, loop, and hiding damaged, duplicate, or low quality media.
- **For Other Apps**: Mola can act as the media picker when other apps ask you to choose photos or videos, single or multiple, and as Mola Viewer, the default app for opening photos and videos.
- **Updates**: Mola checks for new releases, downloads the update in-app, and shows What's New after updating.

## How to Use

1. **Allow Access**: Open the app, read the privacy sheet, and grant photo and video permission.
2. **Browse**: Scroll the Library grid, pinch to change its size, hold Search to filter by date, or long-press an item for quick actions.
3. **Organize**: Switch to Collections for albums, People & Pets, memories, and utilities, or use Search to find media by date, place, or text.
4. **View**: Tap any item for the full-screen viewer, swipe to move between items, pinch to zoom, and tap Info for details.
5. **Edit**: Open the editor from the viewer to adjust, filter, crop, enhance, erase, or stabilize, then save as a copy.
6. **Download AI Models**: Long-press your profile icon in Collections to open hidden settings, where optional models, appearance, fonts, wallpaper engine, Mola Code, and Advance Security live.
7. **Manage**: Use Select for bulk share or delete, hide what you want private, and restore anything from Recently Deleted.

---

## Credits and Attributions

- Liquid glass: [Kyant0](https://github.com/Kyant0/AndroidLiquidGlass) (Apache-2.0)

---

Copyright (C) 2026. Licensed under the [GNU General Public License v3.0](LICENSE).
