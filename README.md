# Vinu

Hear the door. Keep the movie.

Vinu is a free Android app that listens for a knock or your doorbell while you wear headphones. When it hears one, it pauses your movie, lowers the music under a chime, glows in a corner or takes over the screen, whichever you pick. It runs fully offline: the app has no internet access, and what it hears stays on your phone.

- **Download:** get the latest APK from [Releases](https://github.com/harsha20599/listenfor/releases/latest) or from [yemcube.tech/vinu](https://yemcube.tech/vinu). Android 8 or newer. Google Play is coming soon.
- **Help:** ask in the [Vinu help group on Telegram](https://yemcube.tech/vinu/telegram).

## What's in here

- `app/` — the Android app (Kotlin, Jetpack Compose).
- `model/` — training, evaluation and the on-device sound models. Audio sources and their licenses are listed in `model/sources*.csv`; model licenses are in `model/artifacts/`.
- `design/` and `review/` — design rounds and review screenshots.

## Build

```
./gradlew assembleDebug
```

Release builds are signed with a key that isn't in this repository.

## License

MIT. See [LICENSE](LICENSE).
