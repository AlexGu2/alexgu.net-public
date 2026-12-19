# Running the Alex Photos server on the spare PC

This guide puts the server on the spare Windows PC so it keeps your photos, starts by itself when the PC turns on, and is protected by a password. Do it in order. Each step says what you should see, so you know it worked.

You do the steps on the **spare PC**. Nothing here changes anything on your laptop or phone.

## 1. Install Node.js

1. On the spare PC, go to https://nodejs.org and download the **LTS** version for Windows (version 24 or newer).
2. Run the installer. Keep the default options, including "Add to PATH".
3. Open a new **Command Prompt** and type `node --version`. You should see something like `v24.x.x`.

## 2. Get the server onto the PC

Either way, you end up with a folder called `server`.

- **Copy it:** on your laptop, copy the `server` folder from the project (without its `node_modules` and `data` folders) to the spare PC with a USB drive, for example to `C:\AlexPhotos\server`.
- **Or clone it:** if the PC is signed in to GitHub, run `git clone https://github.com/AlexGu2/alexgu.net-public.git C:\AlexPhotos` and use `C:\AlexPhotos\server`.

Then, in Command Prompt:

```bat
cd C:\AlexPhotos\server
npm install
```

You should see "added … packages" and no red errors.

## 3. Choose where the photos are kept

Pick a folder on the drive with the most free space, for example `D:\AlexPhotosData`. Create a file called `settings.cmd` inside the `server` folder with these two lines (change the first one to your folder):

```bat
set "ALEX_PHOTOS_DATA=D:\AlexPhotosData"
set PORT=8080
```

## 4. Bring over what you have already backed up (optional)

On your laptop, everything backed up so far is in `server\data`. Copy the contents of that folder (the `photos` folder, `thumbnails` folder if there is one, `alex-photos.db`, and `auth.json` if you set a password) into the folder you chose in step 3. Do this **before** the first start, with the server not running on either machine. Without it, the app would back everything up again.

## 5. Set the password

**Wait until the Android app with the login screen is installed on your phone**, otherwise the app can't connect once a password exists.

```bat
cd C:\AlexPhotos\server
npm run set-password
```

Type the password (nothing shows while you type), then type it again. You should see "Password saved."

## 6. Start it and allow it through the firewall

```bat
start-server.cmd
```

- Windows will ask whether to let Node.js through the firewall. Tick **Private networks** (your home network) and click **Allow access**. Do not tick Public networks.
- Leave the window open. Open `http://localhost:8080/api/health` in the PC's browser. You should see `{"ok":true,…}`.
- The server writes a log to `server.log` in your data folder.

## 7. Find the PC's address and keep it fixed

1. In Command Prompt, run `ipconfig` and find the **IPv4 Address** of your Wi-Fi or Ethernet connection, for example `192.168.1.20`. This is what you type in the app.
2. Routers hand out addresses that can change. To stop that, open your router's settings page and find "DHCP reservation" or "address reservation" and reserve this address for the spare PC. (The steps differ by router; searching for your router's model plus "DHCP reservation" finds them.)

## 8. Start it automatically when the PC turns on

Open **Command Prompt as administrator** (search for it, right-click, "Run as administrator") and run, all on one line:

```bat
schtasks /Create /TN "Alex Photos Server" /TR "C:\AlexPhotos\server\start-server.cmd" /SC ONSTART /RU SYSTEM /RL HIGHEST /F
```

You should see "SUCCESS". To keep the PC awake so the server is always there, also run:

```bat
powercfg /change standby-timeout-ac 0
```

Restart the PC and wait about a minute. Then open `http://localhost:8080/api/health` again. If you see the `{"ok":true,…}` answer without having started anything, it worked.

To remove the automatic start later: `schtasks /Delete /TN "Alex Photos Server" /F`.

## 9. Connect the phone

In the Alex Photos app, type the PC's address from step 7 (for example `192.168.1.20`), tap **Connect**, and log in with your password. The phone and the PC must be on the same Wi-Fi.

## Updating the server later

The easy way is Git, so an update is one click. The project lives in the GitHub repo `AlexGu2/alexgu.net-public`.

### One time: switch the PC to Git

1. Install **Git for Windows** from git-scm.com (the default choices are fine).
2. Open Command Prompt **as administrator** and clone the project next to the old server folder. The first time, GitHub opens a browser window to sign in; sign in as `AlexGu2`.

   ```
   cd C:\AlexPhotos
   git clone https://github.com/AlexGu2/alexgu.net-public.git repo
   ```

3. Check where your photos are kept. If `C:\AlexPhotos\server\settings.cmd` has a line `set ALEX_PHOTOS_DATA=...` pointing somewhere else (as in step 3 above), nothing needs moving. If it has no such line, your photos are in `C:\AlexPhotos\server\data`, and you must move that folder first: `move C:\AlexPhotos\server\data C:\AlexPhotos\repo\server\data`.
4. Keep your settings, and make `C:\AlexPhotos\server` point at the cloned copy, so the scheduled tasks keep working without changes:

   ```
   copy C:\AlexPhotos\server\settings.cmd C:\AlexPhotos\repo\server\settings.cmd
   ren C:\AlexPhotos\server server-old
   mklink /J C:\AlexPhotos\server C:\AlexPhotos\repo\server
   cd C:\AlexPhotos\server
   npm install --omit=dev
   schtasks /End /TN "Alex Photos Server"
   schtasks /Run /TN "Alex Photos Server"
   ```

5. Open the app and check your pictures still load. Once you are happy, you can delete `C:\AlexPhotos\server-old`.

### Every time after that

Right-click `C:\AlexPhotos\server\update-server.cmd` and choose **Run as administrator**. It downloads the newest version, installs anything new and restarts the server. Your `settings.cmd`, the data folder and the password are never touched, because they are not part of the repo.

## Keeping the photos safe

The spare PC's drive is now the only copy of anything you delete from your phone, so the server can keep a second copy on another drive by itself.

1. Plug in an external drive (or pick a second internal drive), and make a folder on it, for example `E:\AlexPhotosCopy`.
2. Add one line to `settings.cmd` in the `server` folder, then restart the server (see "Updating the server later"):

   ```
   set ALEX_PHOTOS_COPY_TO=E:\AlexPhotosCopy
   ```

3. About 30 seconds after the server starts, and then once a day, it copies every picture that is missing from that folder, checks each new copy against the picture's stored fingerprint, and saves a snapshot of the list of pictures (`alex-photos.db`) beside them. A copy that does not match is not kept.
4. In the app, Settings > Storage > "Second copy of the pictures" says how many pictures are in the copy and when it was last checked, or what went wrong.

The server never deletes anything from the second copy, so a picture you delete in the app stays in the copy. If the external drive is unplugged, the run fails with a message in `server.log` and tries again the next day. Plug it back in before then. The copy does not include passwords or the trash.
