"""art.py의 그림을 SVG, 안드로이드 벡터, 아이폰 에셋으로 내보낸다.

사용법: python build.py            모두 새로 만든다
        python build.py --check    저장된 파일이 art.py와 같은지, 색 대비가 충분한지 확인한다
"""
import json, pathlib, sys

import art
from shapes import SIZE, box, data, keep

HERE = pathlib.Path(__file__).parent
NAMES = json.loads((HERE / "categories.json").read_text(encoding="utf-8"))
HEAD = "LEAP에서 직접 그린 그림. pictograms/art.py에서 만들었으므로 직접 고치지 않는다."


def luminance(color):
    v = [int(color[i:i + 2], 16) / 255 for i in (1, 3, 5)]
    r, g, b = (c / 12.92 if c <= .04045 else ((c + .055) / 1.055) ** 2.4 for c in v)
    return .2126 * r + .7152 * g + .0722 * b


def contrast(a, b):
    a, b = sorted((luminance(a), luminance(b)), reverse=True)
    return (a + .05) / (b + .05)


def drawn(key):
    tile, parts = getattr(art, key)()
    frame = box(0, 0, SIZE, SIZE)
    return tile, [(data(p), color) for p, color in ((keep(p, frame), c) for p, c in parts) if p.bounds and data(p)]


def files():
    for key in NAMES:
        tile, parts = drawn(key)
        whole = [(f"M0,0H{SIZE}V{SIZE}H0Z", tile)] + parts
        yield f"svg/{key}.svg", (f'<svg xmlns="http://www.w3.org/2000/svg" width="{SIZE}" height="{SIZE}" viewBox="0 0 {SIZE} {SIZE}">\n'
                                 f"<!-- {HEAD} -->\n" + "".join(f'<path fill="{c}" d="{d}"/>\n' for d, c in whole) + "</svg>\n")
        yield f"android/drawable/pay_{key}.xml", (
            f'<!-- {HEAD} -->\n<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    android:width="42dp" android:height="42dp" '
            f'android:viewportWidth="{SIZE}" android:viewportHeight="{SIZE}">\n'
            + "".join(f'    <path android:fillColor="{c}" android:pathData="{d}" />\n' for d, c in whole) + "</vector>\n")
        base = f"ios/Payees.xcassets/pay-{key}.imageset/"
        yield base + f"pay-{key}.svg", f'<svg xmlns="http://www.w3.org/2000/svg" width="42" height="42" viewBox="0 0 {SIZE} {SIZE}">' + "".join(
            f'<path fill="{c}" d="{d}"/>' for d, c in whole) + "</svg>\n"
        yield base + "Contents.json", json.dumps({"images": [{"filename": f"pay-{key}.svg", "idiom": "universal"}],
            "info": {"author": "xcode", "version": 1}, "properties": {"preserves-vector-representation": True}}, indent=2) + "\n"
    yield "ios/Payees.xcassets/Contents.json", json.dumps({"info": {"author": "xcode", "version": 1}}, indent=2) + "\n"


def main():
    check, bad = "--check" in sys.argv, []
    for name, text in files():
        path = HERE / name
        if check:
            if not path.exists() or path.read_text(encoding="utf-8") != text:
                bad.append(f"{name}: art.py와 다릅니다. python build.py를 실행하세요.")
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding="utf-8")
    for key in NAMES:
        tile, parts = getattr(art, key)()
        areas = {}
        for path, color in parts:
            areas[color] = areas.get(color, 0) + abs(keep(path, box(0, 0, SIZE, SIZE)).area)
        # 타일과 3:1 이상 벌어지는 색이 그림에서 넓은 두 색 안에 있어야 작은 크기에서 형태가 읽힌다.
        main_colors = sorted(areas, key=areas.get, reverse=True)[:2]
        best = max(contrast(tile, c) for c in main_colors)
        if best < 3:
            bad.append(f"{key}: 타일과 그림의 명암비가 {best:.2f}:1입니다. 3:1 이상이어야 합니다.")
    print("\n".join(bad) or f"{len(NAMES)}개 확인")
    return bool(bad)


if __name__ == "__main__":
    sys.exit(main())
