---
name: testflight
description: Build the OpenCoach iPhone and iPad app and put it on TestFlight, with a text for the testers in Dutch and English. Use when the owner asks for a test build, a TestFlight build, an app version for the phone, or to deploy or upload the app, and when they ask only for the text of a test build. Not for the server (it follows main at night) and not for a release (`delegation.md` "To main", `tools/release.sh`).
---

# The app to TestFlight

The result is two things: a build at Apple and a text the owner can share with it. A build without the text is not done.

**The owner's yes.** An upload goes to Apple and cannot be taken back. The owner asking for this build is the yes for this one
upload, not for the next. You came here by yourself: ask "Shall I put the app on TestFlight?" first.

Why each step is there: `mobile/README.md` "Archive and upload". Only the lead does this, not a builder.

Shell variables do not live on to the next call: start each block with these.

```bash
W=$(git rev-parse --show-toplevel)
S=<your scratchpad>/tf; mkdir -p "$S"
N=$("$W/mobile/iosApp/scripts/build-number.sh" --print)
V=$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$W/mobile/iosApp/OpenCoach/Info.plist")
A="$HOME/Library/Developer/Xcode/Archives/$(date +%F)/OpenCoach $V ($N).xcarchive"   # past midnight: the folder of step 3
```

## 1. What goes in

- `git fetch origin main`, then `git status --short` is empty and `git rev-parse HEAD origin/main` gives the same SHA twice. The build
  number counts the commits, so a branch or an older commit gives a wrong one.
- The last upload is the top heading of `docs/testflight.md`: build number and SHA. The same SHA = nothing new to upload: say so.
- `git log --no-merges --format='%h %s' <that SHA>..HEAD -- mobile` is what is new in the app. A SHA git does
  not know (a build number below 10000) is of the old private repo (ADR 0052): ask its clone for the commits up to the switch, and take the rest from here.
- Another session busy with an app fix (`t3_thread_list`)? Do not wait for it. Say in the report that it is not in this build.

## 2. Is the Mac ready

- `tools/verify.sh --machine`, alone in its call. Busy: the wait line of `CLAUDE.md` "Machine resources".
- Is the screen locked?

  ```bash
  ioreg -n Root -d1 | grep -q '"CGSSessionScreenIsLocked"=Yes' && echo locked || echo unlocked
  ```

  Locked: archive anyway (step 3 works), but steps 4 and 5 will fail. Tell the owner at once that the Mac must be unlocked in
  about five minutes and stay so for five.

## 3. Archive (a heavy job, about 5 minutes)

`run_in_background`, `timeout` 3600000, then `t3_background_wait`. The team id comes from the last archive: never print it or write it
in the repo.

```bash
T=$(/usr/libexec/PlistBuddy -c 'Print :ApplicationProperties:Team' "$(ls -td "$HOME"/Library/Developer/Xcode/Archives/*/OpenCoach*.xcarchive | head -1)/Info.plist")
(cd "$W/mobile/iosApp" && xcodegen) && cd "$W" && tools/verify.sh --run xcodebuild archive \
  -project mobile/iosApp/OpenCoach.xcodeproj -scheme OpenCoach -configuration Release -destination generic/platform=iOS \
  -derivedDataPath "$S/dd" -archivePath "$A" -allowProvisioningUpdates -jobs 2 DEVELOPMENT_TEAM="$T" > "$S/archive.log" 2>&1
rc=$?; echo "exit $rc"; tail -3 "$S/archive.log"; exit $rc
```

- Exit 75: another session was first and nothing started. Wait again, then the same command.
- Good = exit 0 and `** ARCHIVE SUCCEEDED **`. Write the text (step 6) while it runs.
- Do not commit or switch branch until it is done: the number is read during the build.

## 4. Export and check the signature (half a minute)

Check the screen again (step 2). `$S/out` must not exist yet.

```bash
xcodebuild -exportArchive -archivePath "$A" -exportPath "$S/out" \
  -exportOptionsPlist "$W/.claude/skills/testflight/ExportOptions.plist" -allowProvisioningUpdates > "$S/export.log" 2>&1
echo "exit $?"; grep -E "EXPORT|error:|Failed to load" "$S/export.log" | cut -c1-200
"$W/mobile/iosApp/scripts/check-push-signing.sh" "$S/out" --distribution
```

Go on only after `checked: all good`, with the build number of step 1 in it. Anything else: stop, nothing goes to Apple.

**`No Accounts`, `No signing certificate "iOS Distribution" found` or `missing Xcode-Username`** is nearly always the locked screen:
Xcode cannot read its account then. Seen on 2026-12-25: it failed twice while locked, worked with the screen unlocked, and failed again
as soon as it was locked. Ask the owner to unlock the Mac and tell you. Only when it also fails on an unlocked Mac: Xcode > Settings >
Accounts, sign in again. The archive stays good, so do not build again. Do not look in the keychain and do not
change the lock settings.

## 5. Upload (about 2 minutes)

The same archive and the same options, only `destination` differs.

```bash
plutil -replace destination -string upload -o "$S/upload.plist" "$W/.claude/skills/testflight/ExportOptions.plist"
xcodebuild -exportArchive -archivePath "$A" -exportPath "$S/up" -exportOptionsPlist "$S/upload.plist" \
  -allowProvisioningUpdates > "$S/upload.log" 2>&1
echo "exit $?"; grep -E "EXPORT|error:|Upload succeeded" "$S/upload.log" | cut -c1-200
plutil -p "$A/Info.plist" | grep uploadedBuildNumber
```

Good = `Upload succeeded` and `uploadedBuildNumber` is the number of step 1. Not sure whether it arrived: read `$S/upload.log`,
do not just upload again (Apple refuses the same number twice). Then `rm -rf "$S/dd"`. The archive stays: Xcode's Organizer uses it.

## 6. The text for the testers

Put it at the top of `docs/testflight.md`, in the form of the entry under it: heading `## <version> (<build>), <date>, <SHA>`, then
Dutch and English, each in a block without markup, because TestFlight shows plain text. At most 4000 characters per language.

- **Three parts:** what is new, what to test, how to report. Then, if there is one, a known fault they will meet.
- **What is new** is what somebody sees or does differently, at most six lines, the most important first. Ten fixes for large text are one
  line. Nothing about tests, refactoring, the web or the server.
- **What to test** is something you can do: where to go, what to do, what should happen. Take it from what is new and from open issues that wait
  for a real phone (`gh issue list --search "phone in:title"`).
- **Use the words on the screen.** Look a name up in `mobile/shared/src/commonMain/kotlin/dev/opencoach/mobile/i18n/`, in both languages.
- **Does it need a newer server than the last release?** Say so in that line. Testers often run the last release, not `:edge`.
- **Never in the text:** issue numbers, internal codes, SHAs, names of people, health data, a server address. A change that nobody
  has seen on a real phone yet also gets a line under "what to test".
- Plain sentences, "je" and "you", no sales talk.

Commit `docs/testflight.md` and bring it to main the normal way (`delegation.md` "To main"). That is after the upload, so the SHA in the heading
is the one that was built.

## 7. Report to the owner

In Dutch: version and build number, that Apple is still processing it (you cannot see when it is ready), what is not in it, and the
**whole text in a code block per language**, ready to copy. Say where it goes: App Store Connect > OpenCoach > TestFlight > the build > "What to Test".
You cannot fill that in yourself.

Builds between releases may go to the internal group only (ADR 0044 §3). A build for the public link is the owner's choice in App Store Connect,
and the first build of a new version waits there for Apple's review. When the owner says that a build is with the external testers, note it under
its heading in `docs/testflight.md`. Did they skip builds since their last one? Then their text also needs what was new in those.
