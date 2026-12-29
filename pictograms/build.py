"""art.py와 kinds.py의 그림을 SVG로 저장하고 안드로이드 앱과 아이폰 앱에 넣는다.

사용법: python build.py            모두 새로 만든다
        python build.py --check    저장된 파일이 그림의 원본과 같은지, 색 대비가 충분한지 확인한다
"""
import json, pathlib, sys
import xml.etree.ElementTree as ET

import art, kinds
from shapes import SIZE, box, data, keep

HERE = pathlib.Path(__file__).parent
DRAWABLE = "../androidApp/src/main/res/drawable"
ASSETS = "../iosApp/LEAP/Assets.xcassets"
# 그림 원본, 이름 목록, 파일 앞 글자, 아이폰 폴더. 결제처 업종과 앱이 정한 종류에 같은 이름이 있어서 앞 글자로 구별한다.
SETS = [(art, json.loads((HERE / "categories.json").read_text(encoding="utf-8")), "pay", "Payees"),
        (kinds, json.loads((HERE / "kinds.json").read_text(encoding="utf-8")), "kind", "Kinds")]
LOGOS = json.loads((HERE / "logos.json").read_text(encoding="utf-8"))
HEAD = "LEAP에서 직접 그린 그림. pictograms/{}.py에서 만들었으므로 직접 고치지 않는다."


def luminance(color):
    v = [int(color[i:i + 2], 16) / 255 for i in (1, 3, 5)]
    r, g, b = (c / 12.92 if c <= .04045 else ((c + .055) / 1.055) ** 2.4 for c in v)
    return .2126 * r + .7152 * g + .0722 * b


def contrast(a, b):
    a, b = sorted((luminance(a), luminance(b)), reverse=True)
    return (a + .05) / (b + .05)


def drawn(source, key):
    tile, parts = getattr(source, key)()
    frame = box(0, 0, SIZE, SIZE)
    return tile, [(data(p), color) for p, color in ((keep(p, frame), c) for p, c in parts) if p.bounds and data(p)]


def logo(key):
    """회사가 배포한 원본의 도형과 색, 여백을 그대로 두고 허락된 바탕색의 정사각형 가운데에 놓는다."""
    root = ET.fromstring((HERE / LOGOS[key]["file"]).read_text(encoding="utf-8"))
    width, height = (int(root.get(side)) for side in ("width", "height"))
    size, parts = max(width, height), []
    for node in root:
        if node.tag.endswith("}circle"):
            x, y, r = (float(node.get(name)) for name in ("cx", "cy", "r"))
            parts.append((f"M{x - r:g},{y:g}a{r:g},{r:g} 0 1,0 {2 * r:g},0a{r:g},{r:g} 0 1,0 {-2 * r:g},0Z", node.get("fill")))
        elif node.tag.endswith("}path") and set(node.attrib) == {"d", "fill"}:
            parts.append((node.get("d"), node.get("fill")))
        else:
            raise ValueError(f"{key}: 옮길 수 없는 도형 {node.tag} {node.attrib}")
    return size, (size - width) / 2, (size - height) / 2, LOGOS[key]["tile"], parts


def asset(folder, name, svg):
    base = f"{ASSETS}/{folder}/{name}.imageset/"
    yield base + f"{name}.svg", svg
    yield base + "Contents.json", json.dumps({"images": [{"filename": f"{name}.svg", "idiom": "universal"}],
        "info": {"author": "xcode", "version": 1}, "properties": {"preserves-vector-representation": True}}, indent=2) + "\n"


def files():
    for key in LOGOS:
        size, x, y, tile, parts = logo(key)
        head = f"{LOGOS[key]['names'][0]}의 공식 로고. 허락 문구는 docs/brand-services.md에 있다. 색과 모양을 고치지 않는다."
        yield f"{DRAWABLE}/brand_{key}.xml", (
            f'<!-- {head} -->\n<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    android:width="42dp" android:height="42dp" '
            f'android:viewportWidth="{size}" android:viewportHeight="{size}">\n    <path android:fillColor="{tile}" android:pathData="M0,0H{size}V{size}H0Z" />\n'
            f'    <group android:translateX="{x:g}" android:translateY="{y:g}">\n'
            + "".join(f'        <path android:fillColor="{c}" android:pathData="{d}" />\n' for d, c in parts) + "    </group>\n</vector>\n")
        yield from asset("Payees", f"brand-{key}", f'<svg xmlns="http://www.w3.org/2000/svg" width="42" height="42" viewBox="0 0 {size} {size}"><path fill="{tile}" d="M0,0H{size}V{size}H0Z"/>'
            f'<g transform="translate({x:g} {y:g})">' + "".join(f'<path fill="{c}" d="{d}"/>' for d, c in parts) + "</g></svg>\n")
    for source, names, prefix, folder in SETS:
        head = HEAD.format(source.__name__)
        for key in names:
            tile, parts = drawn(source, key)
            whole = [(f"M0,0H{SIZE}V{SIZE}H0Z", tile)] + parts
            yield f"svg/{key if source is art else f'{prefix}-{key}'}.svg", (
                f'<svg xmlns="http://www.w3.org/2000/svg" width="{SIZE}" height="{SIZE}" viewBox="0 0 {SIZE} {SIZE}">\n'
                f"<!-- {head} -->\n" + "".join(f'<path fill="{c}" d="{d}"/>\n' for d, c in whole) + "</svg>\n")
            yield f"{DRAWABLE}/{prefix}_{key}.xml", (
                f'<!-- {head} -->\n<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    android:width="42dp" android:height="42dp" '
                f'android:viewportWidth="{SIZE}" android:viewportHeight="{SIZE}">\n'
                + "".join(f'    <path android:fillColor="{c}" android:pathData="{d}" />\n' for d, c in whole) + "</vector>\n")
            yield from asset(folder, f"{prefix}-{key}", f'<svg xmlns="http://www.w3.org/2000/svg" width="42" height="42" viewBox="0 0 {SIZE} {SIZE}">' + "".join(
                f'<path fill="{c}" d="{d}"/>' for d, c in whole) + "</svg>\n")
        yield f"{ASSETS}/{folder}/Contents.json", json.dumps({"info": {"author": "xcode", "version": 1}}, indent=2) + "\n"


def main():
    check, bad = "--check" in sys.argv, []
    for name, text in files():
        path = HERE / name
        if check:
            if not path.exists() or path.read_text(encoding="utf-8") != text:
                bad.append(f"{name}: 그림의 원본과 다릅니다. python build.py를 실행하세요.")
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding="utf-8")
    for source, names, prefix, _ in SETS:
        for key in names:
            tile, parts = getattr(source, key)()
            areas = {}
            for path, color in parts:
                areas[color] = areas.get(color, 0) + abs(keep(path, box(0, 0, SIZE, SIZE)).area)
            # 타일과 3:1 이상 벌어지는 색이 그림에서 넓은 두 색 안에 있어야 작은 크기에서 형태가 읽힌다.
            main_colors = sorted(areas, key=areas.get, reverse=True)[:2]
            best = max(contrast(tile, c) for c in main_colors)
            if best < 3:
                bad.append(f"{prefix}_{key}: 타일과 그림의 명암비가 {best:.2f}:1입니다. 3:1 이상이어야 합니다.")
    count = " + ".join(str(len(names)) for _, names, _, _ in SETS)
    print("\n".join(bad) or f"그림 {count}개, 로고 {len(LOGOS)}개 확인")
    return bool(bad)


if __name__ == "__main__":
    sys.exit(main())
