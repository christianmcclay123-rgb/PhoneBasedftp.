# Web FTP

A small Android file manager for your website's server, in the style of FileZilla.

- Protocols: **SFTP** (SSH), **FTPS** (FTP over TLS) and plain FTP
- Login with password or SSH private key
- Saved connections, stored encrypted on the phone (Android Keystore)
- Browse folders, upload files from the phone, download, rename, delete (folders too), create folders
- **Edit text files in place** (HTML, CSS, JS, PHP, ...) and save straight back to the server
- SFTP server identity is saved on first connect and checked on every connect after

## Build it

1. Install [Android Studio](https://developer.android.com/studio).
2. Open this folder (`WebFTP`) with **File > Open**. Let Gradle sync; it downloads everything.
3. Plug in your phone (USB debugging on) and press **Run**, or use
   **Build > Build Bundle(s) / APK(s) > Build APK(s)** and copy the APK to your phone.

Command line: `./gradlew assembleDebug` gives `app/build/outputs/apk/debug/app-debug.apk`
(Android Studio creates the Gradle wrapper files on first sync).

## Using it

1. Tap **+**, pick SFTP/FTPS/FTP, enter host, username, password (and a start folder like `/public_html`).
2. Tap the connection to log in. Tap a folder to open it; the back arrow goes up a folder.
3. Tap a file for Edit / Download / Rename / Delete. The three-dot menu has Upload and New folder.

## Notes and limits

- Not yet compiled or tested on a device. Expect to fix a few small errors on first build.
- Use SFTP or FTPS when your host supports them. Plain FTP is not encrypted.
- The text editor opens files up to 500 KB and rejects binary files.
- Folders can't be uploaded or downloaded as a whole yet, only single files.
- SSH keys: RSA and ECDSA work. Ed25519 keys may not on Android.
- Some FTPS servers (e.g. vsftpd with strict TLS session reuse) refuse the data connection. If listing fails on FTPS, try SFTP.
