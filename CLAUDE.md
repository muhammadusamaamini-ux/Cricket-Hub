# Cricket Hub

Cricket schedule + "where to watch" app for Android (WebView) and Windows (Electron).

- `web/index.html` is the whole app UI. Both shells load it. It reads `data/matches.json` from
  `https://raw.githubusercontent.com/muhammadusamaamini-ux/Cricket-Hub/main/data/matches.json`.
- `app/` = Android shell (`MainActivity` opens links in the official app/browser, `AlertReceiver` = match reminders,
  `Updater` = in-app updates). `pc/` = Windows shell (tray, reminders, electron-updater).
- `app/crickethub.keystore` and the app ID `com.usama.crickethub` must never change.
- Pushes to `main` build both apps and publish release `build-N`, **except** pushes that only change `data/**`
  (the daily match-list refresh is not an app update).
- **The commit message becomes the "What's new" text** in the update notification: a short title line, then `- ` bullets.
- Every version must keep "Check for updates" and the update notification with what's new.
- Do not send the user download links for updates; they update from inside the app.

## Official sources only (hard rule)

Only list licensed, official platforms: Tamasha, Myco, Tapmad, ARY Zap, PTV Sports / Geo Super / A Sports / Ten Sports (TV),
the official YouTube channels of PCB, ICC, or other cricket boards, and other broadcasters that an official announcement
(PCB, ICC, PSL, the platform itself) names as a rights holder in Pakistan.
Never add free-streaming sites, "live TV" APK sites, mirrors, or anything not named as an official rights holder.

## data/matches.json

```
{
  "updated": ISO time with +05:00,
  "note": short optional banner text,
  "platforms": { key: { "name", "url"?, "tv"?: true } },      // url = official homepage; tv = TV channel (no link)
  "matches": [ {
      "id": stable slug (never change it once added — reminders use it),
      "series", "title", "format": "test"|"odi"|"t20"|"show", "kind": "match"|"show",
      "start": ISO with +05:00, "end"?: ISO, "timeTBA"?: true, "venue"?,
      "watch": [ { "p": platform key, "free": true|false|null, "url"?: direct official page for this match,
                   "rank"?: 1 = open first, "note"?: e.g. "Free with ads", "Tamasha Pro needed" } ],
      "note"?
  } ],
  "series": [ { "id", "name", "dates", "watch": [...], "note"? } ]
}
```

- `free: true` only when the platform or a reliable report says this match/show is free to watch in Pakistan.
  `false` when it needs a subscription/package. `null` when not confirmed.
- "Watch free" opens the `free: true` option with a link that has the lowest `rank`.
- Pre-match shows go in as their own entries with `"kind": "show"`.
- Remove matches that finished more than 2 days ago. Keep the JSON valid (`python3 -m json.tool`).
