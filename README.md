# PEKO Focus 1.0
DND focus sessions plus optional distraction detection. PEKO does not block apps. No device owner, reset or account removal.

## Get the APK
- GitHub: put the contents of this folder (including `.github`) at the root of a new repo, open Actions, download `peko-focus-apk`.
- Or Android Studio: Open this folder, sync, Build > Build APK(s). Output: `app/build/outputs/apk/debug/app-debug.apk`.

Open the APK on the tablet and allow installing from that source. Builds from different machines or CI runs are signed
with different debug keys, so uninstall the old one before installing a new one (settings are lost).

## Permission checklist
- [ ] Do Not Disturb access (required)
- [ ] Alarms & reminders (recommended for on-time ending)
- [ ] Usage access (optional). If greyed out for a sideloaded app: App info > menu > Allow restricted settings
- [ ] Star important contacts in Contacts

## Blocking (optional, manual)
Settings > Digital Wellbeing & parental controls > Focus mode: pick apps, turn it on. Menus vary by tablet.

## Connect the Pomodoro timer
Copy `web/peko-focus.js` into the PEKO repo, include it, and add to the existing button handlers:

    <script src="peko-focus.js"></script>
    // work start or resume:  window.PekoFocus?.run(remainingSeconds);
    // pause:                 window.PekoFocus?.pause();
    // reset, skip, end:      window.PekoFocus?.end();

Do not call it for breaks or on automatic completion; Android ends the session on its own timer.
The timer should compute time from timestamps, since the page is backgrounded while you confirm.
Changes made in the Android app are not sent back to the web page.

## Limits
- Usage figures are estimates from Android's events, for the current or last session. Split screen counts each visible app.
- Your other DND modes still apply. Force-stopping PEKO cancels its timer; reopen it.

## Tablet tests
Start, pause, resume, end; natural expiry with screen off; reboot mid-session; an alarm during focus;
DND already on beforehand; use a selected app and check the dashboard (and that paused time is excluded).
