# DiscuzHub

[Build the F-Droid edition](docs/fdroid.md) with `./gradlew -Pfdroid :app:assembleRelease`. It keeps local notifications and omits Firebase push, ML Kit translation and on-device AI.

Native Android client for Discuz! X. The 6.3 dashboard uses Kotlin and Jetpack Compose. The thread reader, editor and account tools retain Android Views and Room. This application uses `com.kidozh.discuzhub` and requires Android 8.0 or later.

Use JDK 17 and Android SDK 37. Run `./gradlew testDebugUnitTest assembleDebug` for a local build and `node --test test/*.mjs` for the Play submission tests. [Release and signing guide](docs/release.md) · [Current release notes](docs/releases/6.3.md).

Search, group messages, tasks, collections and portal articles now have native screens. Some forum-specific actions still open the original site. Local notification checks can be delayed by Android. On-device translation and AI require compatible models. The screenshots below show the classic interface.

# Homepage

For detailed information, update and policy, please visit [our homepage](https://discuzhub.kidozh.com/en/)

[简体中文](./README_ZH.md)

[<img src="https://play.google.com/intl/en_us/badges/images/generic/en-play-badge.png"
     alt="Get it on Google Play"
     height="80">](https://play.google.com/store/apps/details?id=com.kidozh.discuzhub)
[<img src="https://fdroid.gitlab.io/artwork/badge/get-it-on.png"
     alt="Get it on F-Droid"
     height="80">](https://f-droid.org/packages/com.kidozh.discuzhub.fdroid/)

# Features

+ App
	- Two basic login types: password and webpage
	- Multiple forums
	- Multiple accounts
	- Dark mode support
	- Notification overview
	- Hot thread and popular trend
+ Forum
	- Browse and read description
	- Filter by tag and category
	- See quick replies
+ Thread
	- Browse
	- Filter by author
	- Sort by time
	- Quick reply
	- Reply to author
	- Rich text support
	- Inline image render support
	- Data saver mode for image
	- Review images and download attachments
+ Post
	- Category type support
	- Image support
	- Meme support
	- Rich text support
	- Draft box auto-backup
	- Failure backup
	- Rich text support
	- Add, delete, clear or modify drafts
+ Notification
	- System push
	- Thread and post update
	- Public and private message view and reply
+ User
	- Basic information
	- HTML bio render
	- View friend, posts and thread
	- GIF avatar support
	- Inline webview
	- Auth freely
	- Full support for mobile BBS
	
# Screenshots

The forums below have no relationship with us and provide no warranty for any functions and support.

## Home

![Homepage](./screenshot/home.jpg)

## Forums

![Homepage](./screenshot/forums.jpg)

## Threads of the forum

![Homepage](./screenshot/forumDisplay.jpg)

## Threads display

![Homepage](./screenshot/threads.jpg)

## Poll

![Homepage](./screenshot/poll.jpg)

## Notifications and pushes

![Homepage](./screenshot/notifications.jpg)

# Open source license

MIT License
