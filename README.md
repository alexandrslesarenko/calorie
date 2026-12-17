[Русская версия](README.ru.md)

# Calorie

An Android calorie counter aimed at weight loss. It recognizes food on a photo or in a
text description with Claude Haiku 5.5 or Gemini 3.5 Flash-Lite, finds packaged products by
barcode in Open Food Facts, keeps a food diary and a weight log, and computes a daily calorie target for your
goal.

The app is released (version 1.0 and later). A ready APK of the latest version is on the
[Releases](https://github.com/alexandrslesarenko/calorie/releases) page. To get updates
automatically, add the repository URL `https://github.com/alexandrslesarenko/calorie` to
[Obtainium](https://github.com/ImranR98/Obtainium): it checks the Releases page and installs
new versions over the old one.

## Features

- Food by photo (camera or gallery), by description in words, by barcode or by hand.
  The recognized dishes can be corrected before saving: names, grams, meal.
- "My dishes": every saved dish is remembered, and repeating it needs no recognition
  request. Answers are also cached, so sending the same photo or text again is free.
  A product can be prepared in advance without eating it (for example from a label photo),
  edited later and shown with a small picture. Search forgives the typos of a small
  keyboard: a neighboring key, an extra or a missed letter.
- Label values for dry pasta or grains while you weigh them cooked: tick "Weighed after
  cooking" and type how much 100 g weigh cooked, the values are converted. The number is
  filled in for you: your own from last time, or the usual one for pasta, rice, grains,
  legumes, meat and fish (by the Open Food Facts category or the name). The app warns when
  the values look cooked already, so they are not converted twice.
- A barcode is kept with the dish: products missing from Open Food Facts are found in "My
  dishes" on the next scan, also offline.
- If the recognition service is overloaded or there is no connection, the request is not
  lost: the app resends it on its own and shows the answer on Today, ready to check and add.
- Diary by meals, balance of each day against the target that day had (a later change of
  weight or activity does not rewrite the past), deficit or surplus over the last week in
  kilograms of fat.
- Weight log with a chart; under it, what was eaten the day before against the day's target,
  so you can see how food moves the weight; the part of it burned on walks and workouts
  (from Pulsar or Health Connect) is marked inside the bar.
- Backup to a file and back: the diary, weight log, daily targets, "My dishes" with
  pictures and the profile as JSON, which can be added to the data on another phone or
  replace it; the diary as CSV for spreadsheets.
- Moving to a new phone by QR code (Settings - Data - "Give"): the new phone's camera opens
  a page served by the old phone over the local Wi-Fi; it opens Calorie or, if the app is
  not installed yet, downloads it from the old phone (GitHub as a fallback). Everything
  moves (no Wi-Fi router needed: the new phone can join the old phone's hotspot): the diary,
  weight log, "My dishes", profile, API keys, spending counters, theme,
  language and other settings (the API keys only if the old phone agrees); the new phone
  asks which parts to take and whether to add them or replace its own, then asks for Health
  Connect access if the moved settings need it. A freshly installed app picks the transfer
  up by itself on the first start. Unsent recognition requests stay on the old phone.
- Daily target from the Mifflin-St Jeor equation, activity level and the chosen pace,
  with safety limits: not below 1200 / 1500 kcal and the basal metabolic rate, at most
  1% of body weight per week, maintenance when the goal is reached or BMI is below 18.5.
- Optional activity from walks and workouts: heart rate from
  [Pulsar](https://github.com/alexandrslesarenko/pulsar) or, in compatibility mode, the
  workouts and heart rate that a watch, the phone or another app (Samsung Health and the
  like) writes to Health Connect. The source is Pulsar, Health Connect or automatic (Pulsar
  where it was running, Health Connect for the rest of the day). Activity can lower the
  activity level set in the profile, but not raise it: walks beyond it do not raise the
  target, what they burn speeds up the weight loss.
- Expenditure from the weight trend: after two weeks of a full diary and regular weigh-ins
  the app measures what you actually burn (what you ate plus what the weight lost) and uses
  it ahead of walks and workouts and the activity level in the profile, but only to lower
  the target, never to raise it; the goal page shows it next to the formula.
- Light and dark theme in the wallpaper color. The app builds the color scheme itself and
  takes only the shade from the system, so the dark theme stays dark and clear on firmware
  whose own palette looks faded (One UI 9); a switch brings back the system palette as is.
- Interface in 9 languages: English, Russian, German, French, Spanish, Italian,
  Japanese, Korean, Chinese (Simplified). Recognized dishes are named in the app language.

## API key: Claude or Gemini

Recognition by photo and description needs your own API key; either service is enough.

- Claude: a key from [platform.claude.com](https://platform.claude.com). It is paid per
  use, separately from Claude subscriptions: about 0.05 cents per photo with Claude Haiku 5.5.
- Gemini: a key from [Google AI Studio](https://aistudio.google.com/apikey). Its free tier
  costs nothing, but on it Google may use what is sent to improve its products; on the
  paid tier it does not.

The app counts the spending of each service itself from the token usage in the answers.
Barcodes, the diary, "My dishes" and cached answers work without a key.

The keys are encrypted with a key from the Android Keystore and excluded from cloud
backup. Moving to a new phone by QR code takes them along: the data goes over the local
network encrypted with a one-time key from the QR code.

### Choosing the recognizer

Settings - Recognition: Claude Haiku 5.5 (default) or Gemini 3.5 Flash-Lite. If the
chosen model is retired, the next one with a key answers instead and the review screen
says so. An overloaded service is waited for in the retry queue, and after the third
refusal in a row the next model with a key answers.

## Privacy

- Photos and descriptions are sent to the Claude API, or to the Gemini API if it is
  chosen or answers as a fallback (on its free tier Google may use them). Photos are
  re-encoded before sending, so EXIF data and geotags do not leave the phone.
- Barcodes are sent to Open Food Facts (no account or key).
- The diary, weight log and profile stay on the phone, unless sending to Health Connect is
  switched on (off by default). Walks and workouts from Pulsar and Health Connect are only
  read and are not sent anywhere.
- Moving to a new phone goes only over the local network, phone to phone, encrypted with
  AES-GCM; the key is in the QR code after "#", which browsers do not send. The old phone
  serves the data only while the QR code is on screen, at most 15 minutes.

## Requirements

- Android 12 (API 31) or newer.
- Google Play services for the barcode scanner.
- A Claude or Gemini API key for photo and text recognition.
- Optional: [Pulsar](https://github.com/alexandrslesarenko/pulsar) or Health Connect for
  walks and workouts. Health Connect is built into Android 14 and newer; on Android 12-13 it
  is a separate app from Google Play.

## Building

JDK 17 and the Android SDK are required. Put the SDK path into `local.properties`
(`sdk.dir=...`) or set `ANDROID_HOME`.

```bash
./gradlew :app:assembleDebug         # APK in app/build/outputs/apk/debug/
./gradlew :app:installDebug          # install on a connected phone
./gradlew :app:assembleRelease       # APK in app/build/outputs/apk/release/
./gradlew :app:testDebugUnitTest     # unit tests, no device and no API calls
```

## Pulsar link

Calorie reads per-minute heart rate on walks and workouts from Pulsar's content provider.
It is guarded by a signature permission, so both apps must be signed with the same key.
The author's builds of both apps share one release key. Builds from source made on one
machine share its debug keystore, so a self-built pair works out of the box, but a
self-built Calorie cannot read a Pulsar installed from its Releases page. If Calorie was
installed before Pulsar, reinstall Calorie to get the permission.

## Health Connect

For watches and apps Pulsar does not know, Calorie reads workouts (`ExerciseSessionRecord`)
and the heart rate inside them (`HeartRateRecord`) from Health Connect. Walking and hiking count as walks, everything else as workouts. A
workout with heart rate is counted the same way as Pulsar's. A workout without heart rate
counts by the kcal its app wrote (active, or total minus the resting part), but never above
a MET estimate for its kind; without kcal it is not counted.

Access is asked for in the profile. When Health Connect is the only source and access is
missing, or the kcal were not allowed, the Settings tab and the Profile tile show a red dot. Health Connect gives data from 30 days before access was granted, older
ones only where it supports the history permission.

In the automatic mode Pulsar wins where it was running, and Health Connect fills the rest
of the day; a walk recorded by both counts once. Pulsar itself can write heart rate to
Health Connect, so a walk the phone detected while Pulsar was measuring has a pulse.

The other way, Calorie can send the diary and the weight log to Health Connect (Settings ->
Data, off by default): each diary entry becomes a `NutritionRecord` (name, meal, kcal,
protein, fat, carbs) and each weigh-in a `WeightRecord`. Switching it on sends the whole
history; after that every save, edit, deletion and import is repeated there within seconds.
Switching it off stops the sending; what was sent stays in Health Connect and is deleted in
its app.

## Disclaimer

Calorie is not a medical device and does not give medical advice. Calorie and nutrient
values from photos and descriptions are estimates and can be wrong. Talk to a doctor
before changing your diet, especially with health conditions.

## License

Copyright 2026 Alexandr Slessarenko

Licensed under the [Apache License, Version 2.0](LICENSE).
