"""Version of a data release.
    next_version.py build/new   choose the next version, place the new database, write database/data.json and the release notes
    next_version.py --record    copy the version from database/data.json into app/build.gradle (after a release was published)
"""
import hashlib
import json
import re
import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
INFO = ROOT / 'database/data.json'
GRADLE = ROOT / 'app/build.gradle'
REPO = 'Zvi-Dorsz-Zion/nekudot-iniyan'


def gradle():
    text = GRADLE.read_text(encoding='utf-8')
    code = re.search(r"findProperty\('appVersionCode'\) \?: '(\d+)'", text)
    name = re.search(r"findProperty\('appVersionName'\) \?: '([\d.]+)'", text)
    return text, code, name


def describe(folder, name, code):
    """place the files of [folder] as version [name]"""
    xz = ROOT / 'database/poi.db.xz'
    if xz.exists():
        raise SystemExit(f'{xz} already exists')
    shutil.copyfile(folder / 'poi.db.xz', xz)
    info = dict(version=name, version_code=code, stamp=(folder / 'db_version.txt').read_text(encoding='utf-8').strip(),
                url=f'https://github.com/{REPO}/releases/download/v{name}/poi.db.xz', xz_sha256=hashlib.sha256(xz.read_bytes()).hexdigest())
    INFO.write_text(json.dumps(info, ensure_ascii=False, indent=1) + '\n', encoding='utf-8')


def notes(folder, name):
    r = json.loads((folder / 'report.json').read_text(encoding='utf-8'))
    s = r['stats']
    new = r['new_localities']
    lines = [f"עדכון נתונים. {r['places']:,} מקומות ב־{r['localities']:,} יישובים.", '',
             f"* נוספו {r['added']:,} מקומות והוסרו {r['removed']:,}.",
             f"* ל־{r['with_phone']:,} מקומות יש טלפון, לעומת {r['with_phone_before']:,} בגרסה הקודמת.",
             f"* הושלמו פרטים חסרים: {s.get('filled_web', 0):,} אתרים, {s.get('filled_addr', 0):,} כתובות, {s.get('filled_hours', 0):,} שעות פתיחה."]
    if new:
        lines.append(f"* יישובים חדשים: {len(new)}.")
    lines += ['', 'מקורות: ' + ' · '.join(f'{k} {v}' for k, v in r['sources'].items()),
              '', 'מידע על כשרות הוא חלקי. יש לבדוק את התעודה בסניף.',
              '', 'הרשימה המלאה של התוספות בקובץ `added.tsv` ודוח מפורט בקובץ `report.json`.']
    (folder / 'notes.md').write_text('\n'.join(lines) + '\n', encoding='utf-8')


def main():
    if sys.argv[1] == '--record':
        info = json.loads(INFO.read_text(encoding='utf-8'))
        text, code, name = gradle()
        if int(info['version_code']) > int(code[1]):
            text = text.replace(code[0], code[0].replace(code[1], str(info['version_code']))).replace(name[0], name[0].replace(name[1], info['version']))
            GRADLE.write_text(text, encoding='utf-8', newline='\n')
        return
    folder = Path(sys.argv[1])
    _, code, name = gradle()
    if len(sys.argv) > 2 and sys.argv[2] == '--same':          # the version written in app/build.gradle, for a release built by hand
        new_code, new_name = int(code[1]), name[1]
    else:
        major, minor, patch = map(int, name[1].split('.'))
        new_code, new_name = int(code[1]) + 1, f'{major}.{minor}.{patch + 1}'
    describe(folder, new_name, new_code)
    notes(folder, new_name)
    print(f'name={new_name}\ncode={new_code}')


if __name__ == '__main__':
    main()
