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

Mola Galery helps you view, search, organize, edit, and protect the photos and videos on your phone. It has a clean style with clear cards by default, and you can turn up the glass effect if you like it. It can use a light or dark theme, and the layout adapts to different screen sizes and font sizes so buttons stay reachable.

You do not need an account. Your photos and videos are not uploaded to the internet. Everything is processed on your phone. The internet is only used to check for app updates, to download optional AI features if you choose them, and to load map pictures and place search when you open the location map.

## Library and Collections

- **Library** shows all your photos and videos, newest first. New photos appear on their own, with no need to restart the app.
- Pinch the grid to make thumbnails bigger or smaller, from 3 to 15 columns. Drag the thin scrollbar on the right to jump quickly through a long library.
- Videos show their length, and favorites show a small heart, right on the thumbnail.
- Tap **Select** to pick many items at once. You can also slide your finger sideways across items to select them quickly, then share or delete them together. Tap **Show Selected** to review only the picked items in a sheet that slides up from the bottom; tap an item there to mark or unmark it without it disappearing, use the share button to share the marked items, or tap **Select** to confirm the marked items and go back to picking.
- Use the filter menu to sort by when items were added or taken, and to show only favorites, edited items, camera photos, items not in an album, photos, videos, screenshots, or items with a chosen star rating from 1 to 5. When you scroll the Library, the bottom bar changes into a Library button with **Year** / **Month** / **All** choices in the middle, so you can switch how photos are grouped; tap the Library button to go back to the full Library and Collections bar. **Year** groups the grid by year with larger thumbnails, **Month** groups it by month, and **All** shows the normal grid. The subtitle under **Library** follows the dates you scroll past.
- Press and hold any item for quick actions such as copy, share, favorite, hide, remove, or set as wallpaper.
- **Collections** groups your media for you:
  - **Memories** brings back photos from this date in past years and old favorites.
  - **Pinned** keeps Favorites, Rated (items with a star rating), Recently Saved, and Map at the top. You can choose what is pinned with Edit Pinned.
  - **Albums** shows the albums and folders already on your phone. You can also create a new album and choose which photos go in it. Hold an album and choose **Reindex This Album** to recognize only that album again; results for other albums stay as they are. This option appears only after items in the album have been indexed and while the indexing model is downloaded.
  - **People & Pets** groups photos of real people and real animals, such as cats, dogs, and birds. Drawings, characters, toys, statues, and app screenshots are kept out. You can name a person from a photo, find that name in Search, remove photos from a group without deleting the files, and hold a photo to add it to People or Pets yourself or move it to another person. You can also select many photos at once, then use the three-dot menu to add them to People or Pets or move them to a person together.
  - **Featured Photos** shows your best-looking photos first.
  - **Shared Albums** lets you pick photos and share them.
  - **Recent Days** shows the last 7 days.
  - **Trips** groups photos from a trip by place and time, when your photos have location information.
  - **Media Types** shows Photos, Videos, and Screenshots with their counts. Tap one to open that type in the grid.
  - **Wallpaper Suggestions** suggests portrait photos that fit your screen nicely as a wallpaper.
  - **Utilities** is explained in its own section below.
- Tap a section title in Collections, such as **Memories** or **People & Pets**, to open its full page with a large cover and a grid of its groups or items. The page header stays at the top while you scroll, with a back button and the section name, so you can return to Collections at any time. Sections can also be folded or unfolded with the small arrow on the right, cards can be made smaller or larger, and **Reorder** lets you arrange the sections in the order you like.

## Search

Tap Search to find photos and videos, or to search collections and albums.

Search understands more than file names. Try an album name, a place, a date such as "12 December" or "last month", a day of the week, or even words that appear inside a photo or screenshot. Results get more complete after Mola finishes recognizing your media in the background.

## Viewing Photos and Videos

- Tap a photo to open it full screen. Swipe left or right for the next photo, or use the thumbnail strip at the bottom to jump to another one.
- Pinch to zoom in up to 15 times. The spot you pinch stays under your fingers, so small text is easier to read and the picture does not jump around when you zoom back out.
- The date at the top also shows the place and time when that information is available.
- With **Zoom to Fill Screen** off, a very tall portrait photo or video fills the width of the screen, from the time line under the date down to just above the bottom buttons.
- Buttons at the bottom let you share, favorite, see details, edit, or delete. Tap the screen to hide or show the buttons.
- If **Show Rating Controls** is on in your profile, **Rating** appears in the viewer three-dot menu with a star icon, in the select-mode three-dot menu to rate all selected items at once, and in the menu when you press and hold an item in the grid. Each opens the rating popup layered above the menu, like a submenu, where you can rate from 1 to 5 stars or remove the rating.
- The details panel is a clean card with the date and file name, Adjust for fixing the date and time, the device or album with a format badge, camera and size details, and a five-value camera row. Below the details is an Add Location button, or Adjust Location when the item already has a location. Tap it to open a map where you can choose where the photo or video was taken, with back and search buttons at the top and the chosen place shown below them. Drag or pinch to move around, tap the exact spot to drop the pin, or type in the bottom search bar and results appear as you type. Tap the blue check button to set the location. Mola saves it on your phone, shows it on the map and next to the date, and makes it searchable. Tap the × next to the location to remove a location you added. A small map also appears when the photo has GPS location, and tapping it opens your maps app.
- The menu in the viewer offers Copy, Extract Text, Check QR Code, Duplicate, Hide or Unhide, Start Slideshow, Add To album, Adjust Info, Set Person Name, and Set as Wallpaper. Choices inside the menu, such as Add To, wallpaper options, and Adjust Info, open as a second popup layered above the menu at the row you tapped, growing out of that spot with a fluid glass motion; tapping outside or pressing Back closes that popup first and leaves the menu open. Adjust Info lets you choose Adjust Date & Time or Adjust Location.
- **Extract Text** reads the words in a photo on your phone and copies them, ready to paste into another app.
- Press and hold a photo in the viewer, or choose **Check QR Code** in the viewer menu, to check the photo you are viewing for a QR code and see what kind it is. For payment codes such as QRIS it shows the country, merchant name, and the amount when one is set, and Open sends the payment QR to an app you choose. When no amount is set, the currency is filled in automatically from the country in the code, you type an amount, see the new payment QR, then Open sends it with that amount. Links open in the browser, Wi-Fi, phone, email, SMS, location, and contact codes open the matching app, and plain text can be copied. It checks only that photo when you tap it.
- HDR photos are shown with their full brightness and color when your phone and the photo support it. Normal photos keep their normal brightness.
- Videos play full screen with play and pause, a seek bar, mute, and looping. HDR videos are shown as HDR when your phone supports them, and smooth high-frame-rate videos stay smooth.
- **Save Frame as Photo** in the video menu (or when you press and hold a video) opens a page where you can play or pause the video and drag the timeline to find the exact moment you want. Tap **Mark Frame** to mark one or more moments; marked frames appear as thumbnails with their times, can be removed one by one, and show as dots on the timeline. Tap Save to save every marked frame as its own photo in the Mola Galery album, or just the current frame when nothing is marked. Saved frames use the video's full size where possible.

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

## Home Screen Widgets

- Add a **Mola Photo Small**, **Mola Photo Large**, or **Mola Photo Wide** widget in fixed size. The photo or video sits inside its home screen cell with a small margin like other widgets, without being squeezed and without a black frame.
- Pick up to 10 photos or videos for the widget with the same Mola media picker. If Require Code at App Start is on, your Mola Code is asked first. After picking, crop each item by dragging to move it and pinching to zoom, or tap Skip to keep the center crop. When you pick more than one, the widget changes to the next item every 5 seconds. A single video plays right in the widget at up to 24 frames per second. Tapping the widget opens the item in Mola Viewer, and videos start playing. Press and hold the widget to change the selection.
- While cropping a widget, tap **Settings** at the top right to open the widget settings page. A preview at the top shows how the widget will look and changes right away as you adjust things, so you can check the result before saving. Tap **Text Position** to put the widget text inside the widget at the bottom, below the widget close under the picture, or hide it. Type your own **Widget Text** up to 32 characters, or leave it empty for the default Mola Galery, and choose the **Text Size** and **Bold** on or off. For a single video widget, **Video Playback** can **Loop** or **Play Once**; after Play Once stops, the widget simply shows the poster frame with no icon in the middle. The **Widget Width** and **Widget Height** sliders make the widget narrower or shorter inside its cell, from 100% down to 70% each. The **Horizontal Position** and **Vertical Position** sliders move it left, right, up, or down inside its cell.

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
  - **Show Rating Controls** — add Rating to the three-dot menu in the viewer, select mode, and the press-and-hold grid menu so you can rate photos and videos from 1 to 5 stars.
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
- **Recently Shared** — photos and videos you shared from Mola, newest first.
- **Recently Viewed** — photos and videos you opened in the viewer, newest first.

In Duplicates, Damaged Files, and Low Quality Media, you can remove items from the list if Mola got it wrong. The files stay in your Library and will not be added back to that list.

## Hidden Settings

Hold your profile picture at the top of Collections to open the hidden settings page. A normal tap still opens your profile.

- **Appearance** — choose Light, Dark, or follow your phone's System setting. The photo viewer and editor always stay dark so pictures stand out.
- **Mola Glass** — a slider in its own card below Appearance that controls how strong the glass look is across the whole app. It starts at 0% for new users, where surfaces are clear solid cards that are easy to read and light on weaker phones. Move it right for a richer glass look, or left for a lighter one. While you drag the slider it stays plain and smooth, and the glass look is applied when you let go. Your choice is saved.
- **Reduce Animation** — a switch in its own card below the Mola Glass slider. It is on for new users. Popups and navigation move faster with less animation, so Mola feels lighter. Turn it off if you prefer the fuller motion. Your choice is saved.
- **Font** — pick the lettering used across the whole app, from the built-in choices, or import your own font file with the + button. Imported fonts can be deleted again at any time.
- **People & Pets** — reset the face groups stored on your phone and scan again. Your photos and videos are not deleted.
- **Mola Feature Configuration** — four **Mola Lighter** switches in one card: Index, Enhance, Eraser, and Stabilizer. Mola Lighter tools use built-in processing, so they work without downloading feature models. They apply from now on; downloaded models and existing results stay.
- **Optional Model** — download only the smart features you want, and delete them again to free up space. Downloads can be paused and resumed, and deleting removes only the size you selected:
  - **Mola Indexing Feature** (about 34 MB) — helps Mola recognize people, pets, and good-looking photos for People & Pets, Featured Photos, Wallpaper Suggestions, duplicates, and text search. Recognition does not start until this is downloaded, unless Mola Lighter Index is on. Each recognition step is remembered separately, so if one step is improved in an update, only that step runs again instead of recognizing your whole library from the start.
  - **Mola Enhance Feature** — Light (about 1 MB), Balanced (about 2 MB), or Smart (about 4 MB) for clearer, bigger photos. Bigger sizes are smarter but heavier.
  - **Mola Stabilizer Feature** — Light (about 3 MB), Balanced (about 8 MB), or Smart (about 16 MB) for steadier videos.
  - **Mola Eraser Feature** — Light (about 30 MB), Balanced (about 106 MB), Smart (about 170 MB), or Ultra (about 185 MB) for removing objects from photos.
- **Wallpaper Engine** — turn Gyro Parallax or Panorama Parallax on or off for live photo wallpapers, and adjust how far and how strongly the image moves.
- **Mola Code** — set a 6-digit code and choose when it is asked: when the app opens, when opening Hidden, and when opening Recently Deleted. You can also turn on encryption so hidden or deleted files are locked with your code and this phone. Turning it on also encrypts files that are already in Hidden and Recently Deleted. Only someone who knows the code on this phone can open them. Copying the encrypted files to another phone will not open them there.
- **Mola Advance Security** — extra protection below Mola Code:
  - **Block Screenshots & Recording** — screenshots, screen recording, and recent-app previews are blocked in Mola. Turning this off asks for your code.
  - **Auto Lock** — locks your code again after you leave Mola, right away or after a short wait you choose.
  - **Intruder Photo** — quietly takes a photo when the wrong code is entered, after 1, 2, or 3 wrong tries, using the front camera or front and back cameras. These photos stay private inside Mola and can only be opened here with your code plus face unlock, fingerprint, or your screen lock. You can view and delete them one by one.
  - **Share Without Location** — when you share from Mola, a copy is sent with photo GPS and video location removed. Other photo metadata stays, and your original file does not change.
  - **Share Without Metadata** — when you share from Mola, a clean copy is sent without EXIF, location, camera, date, and other file metadata. Your original file does not change. If both share options are on, this stronger option is used.

## Fast on Large Libraries and Weaker Phones

Mola is made to stay light even with many thousands of photos:

- Only the photos on screen and a small margin around them are drawn. Thumbnails are prepared ahead only a little, so scrolling and opening the app do not compete with heavy background work.
- Opening the app shows the first screen right away. Heavier jobs such as recognizing media, preparing search, checking for updates, and caching full-screen photos wait until the app has settled or your phone is idle.
- Switching to Collections shows the page first, then fills in covers and counts, instead of making you wait for everything to be calculated.
- The default Mola Glass 0% and Reduce Animation on settings keep the interface clear and light. You can turn the glass and animation up in hidden settings if your phone handles it easily.

Very fast scrolling on a weaker phone can make some thumbnails appear a moment late. That is the trade-off for keeping the app responsive.

## Privacy and Safety

- Your photos and videos are processed on your phone and are not uploaded.
- The internet is only used to check for app updates, to download optional AI features if you choose them, and to load map pictures and place search when you open the location map. Your photos and videos themselves are never uploaded.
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
2. Read the **Privacy for your Media** sheet that appears. It explains that your photos stay on your phone. The sheet fits your screen, scrolls if the text is large, and keeps the buttons visible at the bottom.
3. Tap **Continue** and allow access to photos and videos so Mola can show them. You can also choose only certain photos if you do not want to give access to everything. If you decline, tap **Continue** to try again or **Open Settings** to allow access in your phone settings.
4. Tap a photo or video to open it.
5. Use Collections to see albums and photo groups, or Search to find a photo quickly.
6. Tap your profile picture in Collections for everyday switches, or hold it for hidden settings and optional downloads.

## Important Notes

- If you use a code with encryption turned on, remember your code. If you forget it, encrypted files cannot be opened again. Encrypted files are also tied to this phone, so uninstalling the app or resetting the phone means encrypted files cannot be recovered. Turn encryption off and let the files decrypt first if you plan to move to a new phone.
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
