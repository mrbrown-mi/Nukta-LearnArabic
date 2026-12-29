# Nukta - সহজে আরবি শিক্ষা

Daily Arabic speaking for Bengali speakers in Saudi Arabia.

## Features

- 486 Saudi daily phrases and 410 vocabulary words with Arabic, transliteration, and Bengali meaning
- Alphabet with letter forms, numbers 0–100
- Speaking practice with on-device Whisper speech check, auto-stop when you finish speaking
- Listening practice and quiz modes with voice
- Tap any Arabic word or phrase to hear it spoken
- Bengali or English app language, one at a time from Settings
- Word and phrase library updates without updating the whole app
- Progress, streak, saved words, daily reminder
- No ads

## Library updates

New words and phrases are added in `library.tsv`. The app downloads this small
file and shows the new lessons; the bundled library works offline.

Repository: https://github.com/mrbrown-mi/Nukta-LearnArabic
Library file: `https://raw.githubusercontent.com/mrbrown-mi/Nukta-LearnArabic/main/library.tsv`

## Build

`bash build.sh` (needs Android SDK build-tools and JDK; signing key not included).
Run `native/fetch-model.sh` first to download the Whisper Tiny model into
`assets/` (SHA-256 verified). Native whisper.cpp libraries are built with
`native/CMakeLists.txt` and `native/whisper_jni.cpp` (Android NDK).

Speaking check uses whisper.cpp and the OpenAI Whisper Tiny model (MIT,
see `native/WHISPER-LICENSE-MIT.txt`).

Built with Muse.

## License

GNU General Public License v3.0 — see `LICENSE`.
