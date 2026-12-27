# SetEdit

The open source version of **4A Settings Database Editor**.

[<img src="https://fdroid.gitlab.io/artwork/badge/get-it-on.png"
alt="Get it on F-Droid"
height="80" />](https://f-droid.org/packages/io.github.muntashirakon.setedit)

**WARNING:** I do not guarantee that problems caused by the improper use of this utility can be fixed, and we are unable to help you with any such problems. We support only this app, not your device's system software. Settings Database Editor (SetEdit) is invaluable if you need it, but if you're not careful you're very likely to mess something up.

By default, for your protection, Android prevents you from modifying the **SECURE** and **GLOBAL** tables. If you have Android Jellybean or later, you can remove this protection from an ADB shell using the following command:
```shell
pm grant io.github.muntashirakon.setedit android.permission.WRITE_SECURE_SETTINGS
```
On earlier versions, you can only remove this protection on a rooted device by installing SetEdit to the system partition.

Both `WRITE_SETTINGS` and `WRITE_SECURE_SETTINGS` permissions are optional if you do not need to edit any items.

### Android 14 and Up

This app needs to target API 22 because API 23 (Android M) onwards do not allow it to modify some setting items without elevated permissions such as root or ADB.
In Android 14 onwards, a new restriction has been added that prevents an app targeting API 22 or earlier to be installed without elevated permission.
You can install the application from an ADB shell using the following command:

```shell
adb install --bypass-low-target-sdk-block SetEdit.apk
```

Or, from a rooted shell:

```shell
pm install --bypass-low-target-sdk-block SetEdit.apk
```

(Replace `SetEdit.apk` with the actual file name or location.)

### Autoset (conditional settings)

Choose **Autoset** in the table menu, then **New Item**. A rule sets one or more System, Secure or Global keys while:

- a chosen app is open, or
- another setting has a chosen value.

When that stops being true, the previous values come back.

A rule can also run **Every few minutes**: it sets its keys at once, then again every N minutes
(1 or more), like a cron job. These rules never change values back, and they do not need the
accessibility service, so they keep working if the service is switched off. They are scheduled
with exact alarms and set up again after a reboot or when SetEdit is opened. While the phone sits
idle with the screen off, Android may run them less often (Doze), and some vendors' battery
managers can stop them unless SetEdit is allowed to run in the background.

Matching and values:

- A setting condition compares the watched value by **Equals** (exact text, the default), **Matches regex**
  (Java regex found anywhere in the value; use `^` and `$` to match all of it) or **Number** (`==`, `!=`,
  `>`, `>=`, `<`, `<=`; a value that is not a number never matches). A missing key never matches.
- Each key to set takes a **Fixed value** (the default) or **Find and replace**: a regex run on the key's
  current value and its replacement (`$1` for a group, `\$` for a dollar sign). For example, find `_\d+$`
  and replace with `_120` turns `com.garena.game.mho_13098_60` into `com.garena.game.mho_13098_120`.
  If the pattern does not match, or the key does not exist, the key is left alone. App and setting rules
  replace from the value the key had before the rule took it over, so the result stays the same while
  the rule holds; interval rules replace from the value at each run and skip the write when nothing changes.

Service commands:

- Choose **Service command** in place of a table to run Android's `service` tool instead of setting a key.
  Type its arguments, for example `call vivo_display_enhance 6 i32 9 i32 1 i32 0 i32 1`. Put text with spaces
  in quotes.
- The command runs as SetEdit itself, without root, adb or a shell, so it can only do what Android lets the app
  do.
- In an app or setting rule it runs once each time the rule starts to apply (also after a restart, after you
  edit it, and when the accessibility service is switched back on). In an interval rule it runs every time.
- A command has no previous value, so nothing is undone when the rule stops applying.
- The result is written to logcat under the tag `AutoSet`. A command is stopped after 5 seconds.

Setup:

1. Open SetEdit once and tap **Continue** on Android's permission review screen. The service cannot start before that.
2. For app or setting rules, turn on **Autoset** under Settings → Accessibility. It only watches which app is open; it does not read screen content.
   If you installed the APK from a file manager on Android 13+, first choose **Allow restricted settings** in SetEdit's app info.
3. Allow the writes your rules need: **Modify system settings** for System, and the `WRITE_SECURE_SETTINGS` grant above for Secure and Global.

Behaviour:

- If several active rules set the same key, the most recently activated rule wins.
- A value you change by hand while a rule is active is left alone.
- Rules do not trigger each other, so they cannot loop.
- Turning the service off restores the previous values set by app and setting rules.
- An interval rule writing a key that an app or setting rule holds counts as a change by hand.
- Android does not let apps delete its own System keys. If such a key did not exist before a rule set it, `font_scale` goes back to `1.0` and other keys are set to an empty (null) value where Android allows it.

### License

GNU General Public License v3.0

### Credits

[SetEdit by 4A](https://play.google.com/store/apps/details?id=by4a.setedit22)
