# Trinity Downloader (Android)

Paste, copy or **Share** a link → the video or image is saved in **Download/Trinity Downloader**.

- **YouTube, Pinterest, Instagram, Facebook, X, Vimeo** → full video (yt-dlp engine inside the app)
- **Shutterstock, iStock, Adobe Stock, Freepik, Pexels, Pixabay** → watermarked preview video or image
  (the page is opened in a hidden browser and the preview it plays is saved)
- **Google Images result links** → the original image
- **Canva** → public view links only; may not always work

For reference use. Stock videos need a licence before you publish them.

## APK build (no Android Studio needed)

1. Create a new **private** GitHub repo, e.g. `trinity-downloader`.
2. Upload everything in this folder (keep the `.github` folder — it holds the build).
3. Open **Actions → Build APK**. It runs on every upload (about 6–8 minutes).
4. Open the finished run → **Artifacts → TrinityDownloader-APK** → download, unzip, install on the phone.

All builds use the same signing key (`app/trinity-release.jks`), so a new APK installs over the old one.

## Using it

- **Share** from YouTube / Pinterest / Chrome → *Trinity Downloader*.
- Or copy a link and open the app — it downloads automatically (switch on the main screen).
- If YouTube stops working: tap **Update engine**.
- Done files have **Open** and **Share** buttons (Share sends the file to Claude or WhatsApp, etc.).

The first download after installing takes a little longer while the engine unpacks.
