"""Makes app/libs/booky-icons.aar and the launcher entries of the manifest: one icon for every theme, by day and by night, with every accent.
Run from the project folder after a theme or an accent changed:  python tools/make_icons.py
The colours are read from values/ and values-night/, so an icon always has the colours of the app (the prayer card, the accent, the text on it)."""
import io, os, re, zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, 'app', 'src', 'main', 'res')
MANIFEST = os.path.join(ROOT, 'app', 'src', 'main', 'AndroidManifest.xml')
OUT = os.path.join(ROOT, 'app', 'libs', 'booky-icons.aar')
ARCH = 'M148 388V236C148 170 204 140 256 108C308 140 364 170 364 236V388'
BOOK = 'M256 290C232 268 206 264 188 270V366C206 360 232 364 256 386C280 364 306 360 324 366V270C306 264 280 268 256 290Z'
NS = 'xmlns:android="http://schemas.android.com/apk/res/android"'


def read(p):
    with open(os.path.join(RES, *p.split('/')), encoding='utf-8') as f:
        return f.read()


def styles(s):
    return {n: dict(re.findall(r'<item name="(k\w+)">([^<]+)</item>', b)) for n, b in re.findall(r'<style name="([\w.]+)"[^>]*>(.*?)</style>', s, re.S)}


def colors(p):
    return dict(re.findall(r'<color name="(\w+)">(#\w+)</color>', read(p)))


def rgb(h):
    return [int(h[-6:][i:i + 2], 16) for i in (0, 2, 4)]


def mix(a, b, t):
    return '#%02X%02X%02X' % tuple(round(x + (y - x) * t) for x, y in zip(rgb(a), rgb(b)))


def lum(h):
    c = [v / 255 / 12.92 if v / 255 <= .03928 else ((v / 255 + .055) / 1.055) ** 2.4 for v in rgb(h)]
    return .2126 * c[0] + .7152 * c[1] + .0722 * c[2]


def contrast(a, b):
    x, y = sorted((lum(a), lum(b)), reverse=True)
    return (x + .05) / (y + .05)


def look(p):
    """Background from, background to, arch, book."""
    start, end = p['kHeroStart'], p['kHeroEnd']
    # the card runs from start to end; an icon keeps to the calm part of it, so that arch and book stay readable
    t = 1.0
    while t > .2 and abs(lum(mix(start, end, t)) - lum(start)) > .16:
        t -= .05
    b1, b2 = start, mix(start, end, t)
    if b1 == b2:
        b1, b2 = mix(b1, '#FFFFFF', .10), mix(b2, '#000000', .14)
    mid = mix(b1, b2, .5)
    arch = next((c for c in (p['kAccent'], p['kAccentDark']) if contrast(c, mid) >= 2.2), None) or \
        max((p['kAccent'], p['kAccentDark'], p['kBrand']), key=lambda c: contrast(c, mid))
    if lum(mid) > .5:
        book = p['kBrand']
    else:
        book = p.get('kOnPrimary', '#FFFFFF')
    return b1, b2, arch, book


def palettes():
    out = {}
    themes = re.findall(r'Entry\("(\w+)"', open(os.path.join(ROOT, 'app/src/main/java/com/pdfreader/app/ui/base/Themes.kt'), encoding='utf-8').read())
    accents = re.findall(r'Accent\("(\w+)"', open(os.path.join(ROOT, 'app/src/main/java/com/pdfreader/app/ui/base/Themes.kt'), encoding='utf-8').read())
    base = re.findall(r'<item name="(k\w+)">@color/(\w+)</item>', read('values/themes.xml'))
    day = colors('values/colors.xml')
    for night, folder, cols in ((False, 'values', day), (True, 'values-night', {**day, **colors('values-night/colors.xml')})):
        ts = styles(read(folder + '/themes_palettes.xml')); ac = styles(read(folder + '/themes_accents.xml'))
        for t in themes:
            p = {a: cols[c] for a, c in base if c in cols}
            if t != 'classic':
                p.update(ts['ThemeOverlay.Kitaab.' + t.capitalize()])
            for a in [''] + accents:
                out[t, night, a] = {**p, **(ac['ThemeOverlay.Booky.Accent.' + a.capitalize()] if a else {})}
    return out


def background(b1, b2):
    return f'''<vector {NS} xmlns:aapt="http://schemas.android.com/aapt" android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
    <path android:pathData="M0,0h108v108h-108z"><aapt:attr name="android:fillColor">
        <gradient android:type="linear" android:startX="20" android:startY="20" android:endX="88" android:endY="88" android:startColor="{b1}" android:endColor="{b2}"/>
    </aapt:attr></path>
</vector>'''


def foreground(arch, book):
    return f'''<vector {NS} android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
    <group android:scaleX="0.168" android:scaleY="0.168" android:translateX="10.992" android:translateY="12.336">
        <path android:pathData="{ARCH}" android:strokeColor="{arch}" android:strokeWidth="20" android:strokeLineCap="round" android:strokeLineJoin="round" android:fillColor="#00000000"/>
        <path android:pathData="{BOOK}" android:fillColor="{book}"/>
    </group>
</vector>'''


def mono():
    return foreground('#FFFFFF', '#FFFFFF')


def alias(name, icon, on):
    return f'''        <activity-alias android:name="{name}" android:targetActivity=".ui.auth.SignInActivity" android:enabled="{on}" android:exported="true"
            android:icon="@mipmap/{icon}" android:roundIcon="@mipmap/{icon}" android:label="@string/app_name">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity-alias>
'''


def main():
    files = {}; names = set(); aliases = ''
    x = '<?xml version="1.0" encoding="utf-8"?>\n'
    files['res/drawable/bic_mono.xml'] = x + mono(); names.add(('drawable', 'bic_mono'))
    for (t, night, a), p in palettes().items():
        b1, b2, arch, book = look(p)
        bg = f'bic_bg_{(b1 + b2).replace("#", "").lower()}'; fg = f'bic_fg_{(arch + book[-6:]).replace("#", "").lower()}'
        files[f'res/drawable/{bg}.xml'] = x + background(b1, b2); files[f'res/drawable/{fg}.xml'] = x + foreground(arch, book)
        icon = 'bic_' + '_'.join(s for s in (t, 'night' if night else 'day', a) if s)
        files[f'res/mipmap-anydpi-v26/{icon}.xml'] = x + f'''<adaptive-icon {NS}>
    <background android:drawable="@drawable/{bg}"/>
    <foreground android:drawable="@drawable/{fg}"/>
    <monochrome android:drawable="@drawable/bic_mono"/>
</adaptive-icon>'''
        names |= {('drawable', bg), ('drawable', fg), ('mipmap', icon)}
        first = t == 'booky' and not night and not a
        # must match AppIcon.alias()
        name = '.ui.auth.LoginActivity' if first else '.icon.' + '.'.join(s for s in (t, 'night' if night else '', a) if s)
        aliases += alias(name, icon, 'true' if first else 'false')
    aliases += alias('.icon.original', 'ic_launcher', 'false')
    jar = io.BytesIO()
    with zipfile.ZipFile(jar, 'w') as z:
        z.writestr(zipfile.ZipInfo('META-INF/MANIFEST.MF', (2026, 1, 1, 0, 0, 0)), 'Manifest-Version: 1.0\n\n')
    files['classes.jar'] = jar.getvalue()
    files['AndroidManifest.xml'] = x + f'<manifest {NS} package="com.pdfreader.app.icons">\n    <uses-sdk android:minSdkVersion="26"/>\n</manifest>\n'
    files['R.txt'] = ''.join(f'int {k} {n} 0x0\n' for k, n in sorted(names))
    files['META-INF/com/android/build/gradle/aar-metadata.properties'] = 'aarFormatVersion=1.0\naarMetadataVersion=1.0\nminCompileSdk=1\nminCompileSdkExtension=0\nminAndroidGradlePluginVersion=1.0.0\n'
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with zipfile.ZipFile(OUT, 'w', zipfile.ZIP_DEFLATED) as z:
        for n in sorted(files):
            i = zipfile.ZipInfo(n, (2026, 1, 1, 0, 0, 0)); i.compress_type = zipfile.ZIP_DEFLATED
            z.writestr(i, files[n])
    with open(MANIFEST, encoding='utf-8', newline='') as f:
        s = f.read()
    a, b = s.index('        <activity-alias '), s.rindex('</activity-alias>') + len('</activity-alias>')
    b += s[b:].index('\n') + 1
    nl = '\r\n' if '\r\n' in s else '\n'
    s = s[:a] + aliases.replace('\n', nl) + s[b:]
    with open(MANIFEST, 'w', encoding='utf-8', newline='') as f:
        f.write(s)
    print(len(files), 'files,', aliases.count('<activity-alias'), 'launcher entries')


if __name__ == '__main__':
    main()
