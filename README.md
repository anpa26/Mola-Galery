<p align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="Mola Galery" width="96" />
</p>

<h3 align="center">Mola Galery</h3>

<div align="center">

  [![Version](https://img.shields.io/badge/version-1.3-blue.svg)](app/build.gradle.kts)
  [![License](https://img.shields.io/badge/license-GPL--3.0-green.svg)](LICENSE)
  [![Platform](https://img.shields.io/badge/platform-Android-orange.svg)](#requirements)

</div>

---

<p align="center">A fast and simple photo and video gallery that feels comfortable to use every day.</p>

---

## What Is Mola Galery?

Mola Galery helps you view, search, organize, edit, and protect the photos and videos on your phone. It has a clean look with smooth glass effects and can use a light or dark theme.

You do not need an account. Your photos and videos are not uploaded to the internet. Everything is processed on your phone, and the internet is only used to check for app updates and to download optional AI features if you choose them.

## Library and Collections

- **Library** shows all your photos and videos, newest first. New photos appear on their own, with no need to restart the app.
- Pinch the grid to make thumbnails bigger or smaller, from 3 to 8 columns. Drag the thin glass scrollbar on the right to jump quickly through a long library.
- Videos show their length, and favorites show a small heart, right on the thumbnail.
- Tap **Select** to pick many items at once. You can also slide your finger sideways across items to select them quickly, then share or delete them together.
- Use the filter menu to sort by when items were added or taken, and to show only favorites, edited items, camera photos, items not in an album, photos, videos, or screenshots. Hold the Search button in Library to filter by week, month, or year.
- Press and hold any item for quick actions such as copy, share, favorite, hide, remove, or set as wallpaper.
- **Collections** groups your media for you:
  - **Memories** brings back photos from this date in past years and old favorites.
  - **Pinned** keeps Favorites, Recently Saved, and Map at the top. You can choose what is pinned with Edit Pinned.
  - **Albums** shows the albums and folders already on your phone. You can also create a new album and choose which photos go in it. Hold an album and choose **Reindex This Album** to recognize only that album again; results for other albums stay as they are. This option appears only after items in the album have been indexed and while the indexing model is downloaded.
  - **People & Pets** groups photos of real people and real animals, such as cats, dogs, and birds. Drawings, characters, toys, statues, and app screenshots are kept out. You can name a person from a photo, find that name in Search, remove photos from a group without deleting the files, and hold a photo to add it to People or Pets yourself or move it to another person. You can also select many photos at once, then use the three-dot menu to add them to People or Pets or move them to a person together.
  - **Featured Photos** shows your best-looking photos first.
  - **Shared Albums** lets you pick photos and share them.
  - **Recent Days** shows the last 7 days.
  - **Trips** groups photos from a trip by place and time, when your photos have location information.
  - **Wallpaper Suggestions** suggests portrait photos that fit your screen nicely as a wallpaper.
  - **Utilities** is explained in its own section below.
- Sections in Collections can be folded or unfolded, cards can be made smaller or larger, and **Reorder** lets you arrange the sections in the order you like.

## Search

Tap the magnifying glass to search. You can search photos and videos, or search collections and albums.

Search understands more than file names. Try an album name, a place, a date such as "12 December" or "last month", a day of the week, or even words that appear inside a photo or screenshot. Results get more complete after Mola finishes recognizing your media in the background.

## Viewing Photos and Videos

- Tap a photo to open it full screen. Swipe left or right for the next photo, or use the thumbnail strip at the bottom to jump to another one.
- Pinch to zoom in up to 15 times. The spot you pinch stays under your fingers, so small text is easier to read and the picture does not jump around when you zoom back out.
- The date pill at the top also shows the place and time when that information is available.
- Buttons at the bottom let you share, favorite, see details, edit, or delete. Tap the screen to hide or show the buttons.
- The details panel shows the date, file name, album, format, size, and a small map when the photo has a location. Tap the map to open it in your maps app, or use Adjust to fix the photo's date and time.
- The menu in the viewer offers Copy, Extract Text, Duplicate, Hide or Unhide, Start Slideshow, Add To album, Adjust Info, Set Person Name, and Set as Wallpaper.
- **Extract Text** reads the words in a photo on your phone and copies them, ready to paste into another app.
- HDR photos are shown with their full brightness and color when your phone and the photo support it. Normal photos keep their normal brightness.
- Videos play full screen with play and pause, a seek bar, mute, and looping. HDR videos are shown as HDR when your phone supports them, and smooth high-frame-rate videos stay smooth.

## Editing

Edits are always saved as a new copy, so your original photo or video stays safe and unchanged.

Photo editing has four tabs:

- **Adjust** — brightness, contrast, saturation, exposure, highlights, shadows, warmth, tint, sharpness, vignette, and background blur (bokeh).
- **Filters** — ready-made looks such as Vivid, Warm, Cool, Dramatic, and Mono, with a slider for how strong the effect is.
- **Crop** — drag the frame to crop, pick a shape such as 1:1, 4:3, or 16:9, straighten a tilted photo, fix perspective, flip, or rotate.
- **AI** — optional smart help, explained below.

You can undo and redo changes, copy the edits from one photo and paste them onto another, and save a duplicate without leaving the editor.

Video editing has five tabs:

- **Trim** — drag the handles to keep only the part you want. The preview loops inside the selected part, and the white playhead line in the timeline moves with the video; drag the line or tap inside the selection to jump to that time.
- **Adjust** and **Filters** — the same color tools and looks as photo editing, previewed live on the video.
- **Crop** — pick a shape such as 1:1, 4:3, or 16:9, straighten, fix perspective, flip, or rotate.
- **AI** — Stabilize, explained below. It works together with trim, adjust, filters, and crop.

The video preview has a player bar with play/pause, a seek bar you can drag, the time, and a speaker button to mute or unmute. Tap Done to export the edited video as a new copy with its sound.

Optional AI help runs on your phone:

- **Enhance** makes a photo clearer and bigger, 2 times or 4 times, with a denoise slider to smooth grainy photos. Hold the compare button to see before and after.
- **Eraser** removes something distracting. Paint over the object, person, cable, or text you want gone, and Mola fills the space with the background.
- **Stabilize** reduces camera shake in a video, with sliders for strength and quality. Mola prepares the motion analysis in the background while you edit and caches it, so tapping Stabilize can go straight to rendering. The result keeps the same size and sound, with the edges cropped slightly.

AI features are not installed right away. You download only the ones you want, as explained under Hidden Settings, or turn on a Mola Lighter switch there to use built-in processing without downloading that feature model.

## Wallpaper

- Set any photo as your home screen or lock screen wallpaper.
- Set a photo as a live wallpaper that gently moves when you tilt your phone. There are two movement styles, Gyro Parallax and Panorama Parallax, and both are off until you turn them on.
- Set a video as a live wallpaper, either looping forever or playing once and stopping on the last frame. Live wallpapers are silent and pause when they are not visible, to save battery.

## Your Profile

Tap your profile picture at the top of Collections to open your profile.

- Tap the pencil to change your name. After you change the name, tap the profile picture to choose or change your profile photo.
- If your profile photo shows your face clearly, Mola can recognize you in your photos. Those photos appear under your name in People & Pets, and Memories can show "Memories with" your name. This needs the optional indexing download described below.
- Profile switches let you choose how Mola behaves:
  - **View Full HDR** — show HDR photos and videos at full brightness.
  - **Zoom to Fill Screen** — photos fill the whole screen and viewer buttons stay hidden until you tap.
  - **Show Featured Content** — show or hide Featured Photos in Collections.
  - **Autoplay Motion** — videos start playing on their own when opened.
  - **Loop Video** — videos repeat when they finish.
  - **Hide Damaged Files** — keep unreadable photos and videos out of Library, Search, and Collections. They stay listed under Utilities.
  - **Hide Duplicate Files** — show only the best copy of each duplicate group. All copies stay listed under Utilities.
  - **Hide Low Quality Media** — keep blurry, poorly lit, or very small photos and low-quality videos out of the way. They stay listed under Utilities.
- **About Mola** shows app information and the version.

Your choices are saved and stay in place after you close the app.

## Utilities

Open **Collections**, then **Utilities**, for helpful cleanup lists:

- **Hidden** — photos and videos you hid. They do not appear in Library, Search, or Collections until you unhide them. Hiding does not delete the file.
- **Map** — all your photos that have a location, shown on a map.
- **Recently Deleted** — deleted items wait here first, so you can restore them. Deleting from here is permanent and cannot be undone.
- **Duplicates** — photos that are the same or very similar, grouped together, with the suggested copy to keep shown first.
- **Damaged Files** — photos and videos that could not be read properly.
- **Low Quality Media** — blurry, poorly lit, or very small photos, and videos with low resolution or quality.

In Duplicates, Damaged Files, and Low Quality Media, you can remove items from the list if Mola got it wrong. The files stay in your Library and will not be added back to that list.

## Hidden Settings

Hold your profile picture at the top of Collections to open the hidden settings page. A normal tap still opens your profile.

- **Appearance** — choose Light, Dark, or follow your phone's System setting. The photo viewer and editor always stay dark so pictures stand out.
- **Font** — pick the lettering used across the whole app, from the built-in choices, or import your own font file with the + button. Imported fonts can be deleted again at any time.
- **People & Pets** — reset the face groups stored on your phone and scan again. Your photos and videos are not deleted.
- **Mola Feature Configuration** — four **Mola Lighter** switches in one card: Index, Enhance, Eraser, and Stabilizer. Mola Lighter tools use built-in processing, so they work without downloading feature models. They apply from now on; downloaded models and existing results stay.
- **Optional Model** — download only the smart features you want, and delete them again to free up space. Downloads can be paused and resumed, and deleting removes only the size you selected:
  - **Mola Indexing Feature** (about 34 MB) — helps Mola recognize people, pets, and good-looking photos for People & Pets, Featured Photos, Wallpaper Suggestions, duplicates, and text search. Recognition does not start until this is downloaded, unless Mola Lighter Index is on.
  - **Mola Enhance Feature** — Light (about 1 MB), Balanced (about 2 MB), or Smart (about 4 MB) for clearer, bigger photos. Bigger sizes are smarter but heavier.
  - **Mola Stabilizer Feature** — Light (about 3 MB), Balanced (about 8 MB), or Smart (about 16 MB) for steadier videos.
  - **Mola Eraser Feature** — Light (about 30 MB), Balanced (about 106 MB), Smart (about 170 MB), or Ultra (about 185 MB) for removing objects from photos.
- **Wallpaper Engine** — turn Gyro Parallax or Panorama Parallax on or off for live photo wallpapers, and adjust how far and how strongly the image moves.
- **Mola Code** — set a 6-digit code and choose when it is asked: when the app opens, when opening Hidden, and when opening Recently Deleted. You can also turn on encryption so newly hidden or deleted files are locked with your code. Only someone who knows the code can open them.
- **Mola Advance Security** — extra protection below Mola Code:
  - **Block Screenshots & Recording** — screenshots, screen recording, and recent-app previews are blocked in Mola. Turning this off asks for your code.
  - **Auto Lock** — locks your code again after you leave Mola, right away or after a short wait you choose.
  - **Intruder Photo** — quietly takes a photo when the wrong code is entered, after 1, 2, or 3 wrong tries, using the front camera or front and back cameras. These photos stay private inside Mola and can only be opened here with your code plus face unlock, fingerprint, or your screen lock. You can view and delete them one by one.

## Privacy and Safety

- Your photos and videos are processed on your phone and are not uploaded.
- The internet is only used to check for app updates and to download optional AI features if you choose them.
- You do not need an account, and you can allow access to all photos or only certain ones.
- Hide private photos or videos, and protect them with a 6-digit code and encryption.
- Deleted photos and videos go to Recently Deleted first, so they can still be restored before they are deleted forever.
- If a newer version of Mola is available, the app can tell you and help you download and install it.

## Using Mola With Other Apps

- When another app asks you to pick a photo or video, you can choose Mola as the picker. It uses the same familiar grid, with All, Photos, and Videos tabs when both are allowed. Pick one item, or pick several and tap Done. Hidden and deleted items are never shown.
- You can also make **Mola Viewer** your default app for opening photos and videos from other apps, with the same zoom, details, editing, and menu. Pressing Back returns you to the app you came from.
- If your Mola Code is required at app start, it is asked before the picker or viewer opens.

## Getting Started

1. Open Mola Galery.
2. Read the privacy explanation that appears.
3. Allow access to photos and videos so Mola can show them. You can also choose only certain photos if you do not want to give access to everything.
4. Tap a photo or video to open it.
5. Use Collections to see albums and photo groups, or Search to find a photo quickly.
6. Tap your profile picture in Collections for everyday switches, or hold it for hidden settings and optional downloads.

## Important Notes

- If you use a code with encryption turned on, remember your code. If you forget it, encrypted files cannot be opened again.
- Optional AI features need to be downloaded first and will use extra storage space. Larger sizes can take longer and use more battery.
- Recognizing people, pets, and places needs clear faces or animals in the photo, and location information for Map and Trips. Empty sections are normal when that information is missing.
- Some features, such as HDR photos and videos, only work when your phone and the file support them.
- Deleting a photo or video from Recently Deleted is permanent and cannot be undone.
- Changing a photo's date, hiding, or deleting files made by other apps may ask for extra permission from your phone. Mola will offer it when needed.

## Requirements

- Android 10 or newer
- A 64-bit phone

---

## Credits

- Liquid glass: [Kyant0](https://github.com/Kyant0/AndroidLiquidGlass) (Apache-2.0)

---

Copyright (C) 2026. Licensed under the [GNU General Public License v3.0](LICENSE).
