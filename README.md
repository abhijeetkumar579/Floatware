# Floating Browser

A native Android (Kotlin) app that shows a small, draggable, resizable web browser **on top of
other apps and games**. Launch it from a **Quick Settings tile** or from the app. When you close
it, it disappears completely (no permanent bubble).

## How it works
- `MainActivity` - the single Home screen: open button, permission status, bookmarks, settings.
- `FloatingBrowserService` - foreground service that owns the overlay window (WebView, URL bar,
  back/forward/reload/home, bookmark, settings menu, drag handle, resize handle).
- `BrowserTileService` - the Quick Settings tile. Starts the service directly; if the overlay
  permission is missing it opens the permission screen via `LaunchActivity`.
- `Prefs` - SharedPreferences: last URL, desktop mode, window size/position, bookmarks (JSON).
- No third-party libraries. Min Android 10 (API 29), target Android 14 (API 34).

## Build the APK with GitHub only (phone-friendly)
1. In your phone browser open github.com (use "Desktop site" in the browser menu) and create a
   **new repository** (tick "Add a README file").
2. **Add file > Create new file**. Type `.github/workflows/build.yml` as the name (typing `/`
   creates folders) and paste the contents of `build.yml` from this project. Commit.
3. **Add file > Upload files** and upload `project.zip` (or upload every file keeping the same
   folders). Commit. The workflow unpacks the zip, commits the sources, and builds.
4. Open the **Actions** tab > the latest "Build APK" run > scroll to **Artifacts** >
   download **FloatingBrowser-APK** (a zip containing `app-debug.apk`).
5. Unzip, open `app-debug.apk`, allow "Install unknown apps" for your browser/files app, install.

Every later edit you commit in the GitHub web editor rebuilds the APK automatically. You can
also run it manually: Actions > Build APK > Run workflow.

## First run
1. Open the app, tap **Grant permission**, enable "Display over other apps" for Floating Browser.
2. Allow notifications (Android 13+). The service notification has a **Close** button.
3. Add the tile: swipe down twice > pencil/Edit > drag **Floating Browser** into the active area.
   (Samsung: Quick panel > "+" > Edit buttons. The wording varies by phone.)
4. In a game: swipe down, tap the tile. Tapping it while open brings the window back to front.

## Honest limitations
- While open, the browser window takes keyboard/back-key focus; touches outside it still reach the game.
- The on-screen keyboard can cover a window placed low on the screen; drag it higher while typing.
- Some games or phones pause when system panels open, and aggressive battery savers may kill the service.
- Google sign-in and some sites block embedded WebViews; saved logins depend on the site.
- Session restore saves the last URL, window geometry, bookmarks and settings (cookies persist
  on disk, so many sites stay signed in). Back/forward history is not restored.
- No downloads, file uploads or full-screen video.
- The APK is a debug build (signed with the standard debug key); fine for personal use.
