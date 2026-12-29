#!/usr/bin/env python3
"""Dodaje do wygenerowanego projektu Androida wtyczkę Level Up (limity, powiadomienia, kolory pasków)."""
import os, re, shutil, sys

root = os.path.join('android', 'app', 'src', 'main')
pkg_dir = os.path.join(root, 'java', 'app', 'levelup', 'planner')
os.makedirs(pkg_dir, exist_ok=True)
for f in os.listdir(os.path.join('native', 'android')):
    if f.endswith('.java'):
        shutil.copy(os.path.join('native', 'android', f), os.path.join(pkg_dir, f))

# ikona powiadomień
dr = os.path.join(root, 'res', 'drawable')
os.makedirs(dr, exist_ok=True)
open(os.path.join(dr, 'ic_stat_levelup.xml'), 'w').write(
    '<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" '
    'android:viewportWidth="24" android:viewportHeight="24"><path android:fillColor="#FFFFFF" '
    'android:pathData="M3,9h2v6H3z M5,7h2v10H5z M7,11h10v2H7z M17,7h2v10h-2z M19,9h2v6h-2z"/></vector>')

vg = os.path.join('android', 'variables.gradle')
if os.path.exists(vg):
    g = open(vg).read()
    open(vg, 'w').write(re.sub(r'minSdkVersion = \d+', 'minSdkVersion = 26', g))

mp = os.path.join(root, 'AndroidManifest.xml')
m = open(mp, encoding='utf-8').read()
if 'LimitService' in m:
    print('Manifest już załatany'); sys.exit(0)
if 'xmlns:tools' not in m:
    m = m.replace('<manifest ', '<manifest xmlns:tools="http://schemas.android.com/tools" ', 1)
perms = ''.join('    <uses-permission android:name="android.permission.%s" />\n' % p for p in [
    'POST_NOTIFICATIONS', 'FOREGROUND_SERVICE', 'FOREGROUND_SERVICE_SPECIAL_USE', 'SYSTEM_ALERT_WINDOW',
    'RECEIVE_BOOT_COMPLETED', 'VIBRATE', 'USE_EXACT_ALARM'])
perms += '    <uses-permission android:name="android.permission.PACKAGE_USAGE_STATS" tools:ignore="ProtectedPermissions" />\n'
perms += ('    <queries>\n        <intent>\n            <action android:name="android.intent.action.MAIN" />\n'
          '            <category android:name="android.intent.category.LAUNCHER" />\n        </intent>\n    </queries>\n')
comps = ('        <service android:name=".LimitService" android:exported="false" android:foregroundServiceType="specialUse">\n'
         '            <property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="app_usage_limits" />\n'
         '        </service>\n'
         '        <receiver android:name=".BootReceiver" android:exported="true">\n'
         '            <intent-filter><action android:name="android.intent.action.BOOT_COMPLETED" /></intent-filter>\n'
         '        </receiver>\n')
assert '</application>' in m and '</manifest>' in m
m = m.replace('</application>', comps + '    </application>', 1)
m = m.replace('</manifest>', perms + '</manifest>', 1)
open(mp, 'w', encoding='utf-8').write(m)
print('Załatano AndroidManifest.xml i dodano pliki Javy')
