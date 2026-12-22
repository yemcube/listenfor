# M7 W2: rename Listen For to Vinu (m7-vinu, off master 31d4fc4)

## Done
- Every user-visible "Listen For" in app/src is now "Vinu": app label, quick-settings tile label (manifest, tile code and the add-tile prompt), Home header, Settings, alert screen ("Vinu · now"), setup and reminder copy, health card, the "updated" notification, "start from Vinu" errors, licence notice, and export file names (vinu-*.zip, vinu-diagnostics-*).
- Not changed: applicationId/package com.littyl.listenfor, class and file names (ListenFor, ListenTile), prefs and file keys, channel IDs, the listenfor: intent scheme, log tags, model/ and docs/.
- Notification channel display names never contained the name, so none changed.

## Proof
`grep -rIn "Listen For" app/src` prints nothing (main, test, androidTest, debug).
Left on purpose, lowercase verb phrases: ProfileScreen "Listen for one knock", Home "Listen for" / "Listening for", Room checks "Listen back".
Internal only: com.littyl.listenfor (package, authorities, URI scheme), class ListenFor, thread and log tag names.

## Tests
- Build assembleDebug and assembleDebugAndroidTest: ok. Unit tests: 66 run, 0 failed.
- SetupDeniedTest now looks for "Vinu can’t hear your door without it.".
