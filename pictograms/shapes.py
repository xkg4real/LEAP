"""픽토그램을 그리는 도형. 모두 96×96 좌표이고 y는 아래로 커진다."""
import math

import pathops

SIZE = 96
# LEAP 로고 빗금의 기울기(가로 17, 세로 36). 그림자, 빨대, 안테나, 비가 모두 이 각도를 쓴다.
SLANT = 17 / 36
ANGLE = math.degrees(math.atan(SLANT))
K = 0.5522847498


def _path(draw):
    path = pathops.Path()
    draw(path.getPen())
    return path


def poly(*points):
    def draw(pen):
        pen.moveTo(points[0])
        for p in points[1:]:
            pen.lineTo(p)
        pen.closePath()
    return _path(draw)


def curve(start, *steps):
    """점 하나면 직선, 셋이면 3차 곡선."""
    def draw(pen):
        pen.moveTo(start)
        for step in steps:
            pen.lineTo(step) if isinstance(step[0], (int, float)) else pen.curveTo(*step)
        pen.closePath()
    return _path(draw)


def oval(x, y, rx, ry=None):
    ry = rx if ry is None else ry
    a, b = rx * K, ry * K
    return curve((x + rx, y), ((x + rx, y + b), (x + a, y + ry), (x, y + ry)), ((x - a, y + ry), (x - rx, y + b), (x - rx, y)),
                 ((x - rx, y - b), (x - a, y - ry), (x, y - ry)), ((x + a, y - ry), (x + rx, y - b), (x + rx, y)))


def box(x, y, w, h, r=0):
    """r은 숫자 하나 또는 (왼쪽 위, 오른쪽 위, 오른쪽 아래, 왼쪽 아래)."""
    a, b, c, d = (r,) * 4 if isinstance(r, (int, float)) else r
    a, b, c, d = (min(v, w / 2, h / 2) if isinstance(r, (int, float)) else v for v in (a, b, c, d))
    k = 1 - K
    return curve((x + a, y), (x + w - b, y), ((x + w - b * k, y), (x + w, y + b * k), (x + w, y + b)),
                 (x + w, y + h - c), ((x + w, y + h - c * k), (x + w - c * k, y + h), (x + w - c, y + h)),
                 (x + d, y + h), ((x + d * k, y + h), (x, y + h - d * k), (x, y + h - d)),
                 (x, y + a), ((x, y + a * k), (x + a * k, y), (x + a, y)))


def bar(p, q, width, round=True):
    """두 점을 잇는 막대. 둥근 끝은 점 바깥으로 폭의 절반만큼 나간다."""
    length = math.hypot(q[0] - p[0], q[1] - p[1])
    e = width / 2 if round else 0
    shape = box(-e, -width / 2, length + 2 * e, width, e)
    return move(turn(shape, math.degrees(math.atan2(q[1] - p[1], q[0] - p[0])), 0, 0), *p)


def _map(path, f):
    out = pathops.Path()
    pen = out.getPen()
    for verb, pts in path.segments:
        pts = [f(*p) for p in pts]
        if verb == "qCurveTo":
            pen.qCurveTo(*pts)
        else:
            getattr(pen, verb)(*pts)
    return out


def move(path, dx, dy):
    return _map(path, lambda x, y: (x + dx, y + dy))


def turn(path, degrees, cx=48, cy=48):
    c, s = math.cos(math.radians(degrees)), math.sin(math.radians(degrees))
    return _map(path, lambda x, y: (cx + (x - cx) * c - (y - cy) * s, cy + (x - cx) * s + (y - cy) * c))


def join(*paths):
    return _op(pathops.PathOp.UNION, *paths)


def cut(path, *others):
    return _op(pathops.PathOp.DIFFERENCE, path, *others)


def keep(path, *others):
    return _op(pathops.PathOp.INTERSECTION, path, *others)


def _op(kind, first, *rest):
    for other in rest:
        first = pathops.op(first, other, kind)
    return first


def beyond(x):
    """높이 48에서 x를 지나는 빗금의 오른쪽 전체."""
    return poly((x + 148 * SLANT, -100), (400, -100), (400, 200), (x - 152 * SLANT, 200))


def shade(path, x):
    return keep(path, beyond(x))


def along(x, y, length):
    """(x, y)에서 빗금을 따라 위로 length만큼 간 점."""
    h = math.hypot(17, 36)
    return x + length * 17 / h, y - length * 36 / h


def data(path):
    """SVG와 안드로이드 벡터가 함께 읽는 경로 문자열."""
    n = lambda v: f"{v:.2f}".rstrip("0").rstrip(".").replace("-0", "0") if abs(v) < 0.005 else f"{v:.2f}".rstrip("0").rstrip(".")
    letter = {"moveTo": "M", "lineTo": "L", "curveTo": "C"}
    out = []
    for verb, pts in path.segments:
        if verb in ("closePath", "endPath"):
            out.append("Z")
        elif verb == "qCurveTo":
            # TrueType 방식으로 생략된 중간 점을 되살린다.
            for i, p in enumerate(pts[:-1]):
                end = pts[-1] if i == len(pts) - 2 else ((p[0] + pts[i + 1][0]) / 2, (p[1] + pts[i + 1][1]) / 2)
                out.append("Q" + " ".join(f"{n(x)},{n(y)}" for x, y in (p, end)))
        else:
            out.append(letter[verb] + " ".join(f"{n(x)},{n(y)}" for x, y in pts))
    return "".join(out)
