"""앱이 정한 종류와 메뉴의 픽토그램 33개. 그리는 규칙과 색은 art.py와 같다. 함수 이름이 파일 이름이다."""
from art import BERRY, BLUE, BROWN, DEEP, GRAY, INK, KRAFT, MINT, NAVY, ORANGE, PINK, RED, SKY, TEAL, WHITE, YELLOW, mix
from shapes import ANGLE, along, bar, box, curve, cut, join, keep, move, oval, poly, shade, turn


def coin(x, y, r):
    face = oval(x, y, r * .7)
    return [(oval(x, y, r), YELLOW), (face, mix(YELLOW, ORANGE, .6)), (keep(face, bar(along(x, y, -r), along(x, y, r), r / 3)), YELLOW)]


def deposit():
    body = box(12, 13, 72, 66, 11)
    arms = join(*(turn(bar((50, 46), (50, 25), 6.5), ANGLE + spin, 50, 46) for spin in (0, 90, 180, 270)))
    return BLUE, [(join(box(20, 74, 14, 13, 3), box(62, 74, 14, 13, 3)), INK), (body, WHITE), (shade(body, 62), mix(WHITE, BLUE, .24)),
                  (join(box(19, 26, 6, 12, 3), box(19, 54, 6, 12, 3)), INK), (join(arms, oval(50, 46, 13.5)), INK), (oval(50, 46, 6), YELLOW)]


def savings():
    body = oval(46, 56, 31, 24)
    legs = join(box(24, 68, 12, 20, 4), box(56, 68, 12, 20, 4))
    pig, skin = join(body, legs, box(66, 46, 22, 20, 7), poly((56, 24), (74, 30), (66, 46), (52, 40))), mix(RED, BERRY, .4)
    return YELLOW, [(keep(oval(42, 22, 11.5), box(0, 0, 96, 34.5)), WHITE), (oval(42, 22, 7.4), mix(YELLOW, ORANGE, .6)), (pig, skin), (shade(pig, 66), mix(skin, INK, .24)), (box(31, 33.5, 22, 5, 2.5), INK),
                    (oval(66, 48, 3.6), INK), (join(oval(79, 53, 1.8), oval(79, 59, 1.8)), INK)]


def cma():
    pot = poly((27, 66), (69, 66), (64, 104), (32, 104))
    left = curve((48, 58), ((46, 44), (34, 38), (18, 40)), ((20, 54), (32, 62), (48, 58)))
    right = curve((48, 52), ((50, 40), (62, 34), (78, 36)), ((76, 50), (64, 56), (48, 52)))
    return PINK, [(bar((48, 66), (48, 26), 5.5), TEAL), (join(left, right), TEAL), *coin(48, 20, 15),
                  (pot, BROWN), (shade(pot, 60), mix(BROWN, INK, .35)), (box(22, 60, 52, 12, 5), KRAFT)]


def invest():
    parts = []
    for x, y, color, side in ((14, 58, SKY, 39), (39, 40, YELLOW, 59), (64, 20, ORANGE, 78)):
        column = box(x, y, 18, 110 - y, (5, 5, 0, 0))
        parts += [(column, color), (shade(column, side), mix(color, ORANGE, .5) if color == YELLOW else mix(color, NAVY, .22))]
    return NAVY, parts


def cash():
    note = turn(box(20, 14, 58, 40, 4), -10, 48, 34)
    purse = box(9, 36, 76, 48, 12)
    return MINT, [(note, TEAL), (turn(oval(48, 28, 8), -10, 48, 34), mix(TEAL, MINT, .6)), (purse, INK), (shade(purse, 56), mix(INK, WHITE, .17)),
                  (box(60, 51, 31, 18, 9), ORANGE), (oval(70, 60, 4), WHITE)]


def loan():
    # 엄지가 손바닥 위로 살짝 뜬 펼친 손. 동전은 손에 얹혀 아래가 가린다.
    hand = curve((20, 60), ((30, 52), (42, 53), (50, 60)), (64, 60), ((74, 60), (74, 72), (64, 72)), (50, 72), ((54, 75), (58, 75.5), (62, 74)),
                 (80, 61), ((90, 55), (97, 66), (88, 73)), (66, 88), ((58, 93), (52, 93), (44, 91)), (20, 86))
    return BERRY, [*coin(56, 38, 24), (hand, mix(WHITE, KRAFT, .35)), (box(-4, 55, 28, 36, 3), SKY), (box(-4, 55, 16, 36), BLUE)]


def asset():
    front, top = box(14, 40, 68, 46, (0, 0, 6, 6)), poly((14, 40), (27, 21), (69, 21), (82, 40))
    return GRAY, [(top, mix(WHITE, GRAY, .34)), (front, WHITE), (shade(front, 62), mix(WHITE, GRAY, .26)), (poly((42, 21), (54, 21), (56, 40), (56, 56), (40, 56), (40, 40)), ORANGE),
                  (box(22, 70, 18, 5, 2.5), mix(WHITE, INK, .55))]


def salary():
    notes = turn(box(24, 8, 44, 50, 4), 9, 48, 40), turn(box(24, 12, 44, 50, 4), -6, 48, 40)
    cover = box(17, 42, 62, 70, 6)
    return TEAL, [(notes[0], mix(WHITE, TEAL, .3)), (notes[1], WHITE), (turn(oval(46, 27, 7.5), -6, 48, 40), mix(WHITE, TEAL, .5)), (cover, KRAFT),
                  (shade(cover, 60), mix(KRAFT, BROWN, .3)), (poly((17, 48), (17, 42), (79, 42), (79, 48), (48, 62)), mix(KRAFT, WHITE, .4)), (oval(48, 76, 9), RED)]


def transfer():
    nose = (88, 14)
    return ORANGE, [(poly(nose, (6, 42), (34, 55)), WHITE), (poly(nose, (34, 55), (39, 84), (50, 64)), mix(WHITE, INK, .5)), (poly(nose, (47, 61), (70, 82)), mix(WHITE, ORANGE, .22))]


def incoming():
    pouch = curve((36, 40), (60, 40), ((70, 48), (86, 58), (86, 74)), ((86, 90), (70, 96), (48, 96)), ((26, 96), (10, 90), (10, 74)), ((10, 58), (26, 48), (36, 40)))
    neck = poly((24, 14), (36, 21), (48, 13), (60, 21), (72, 14), (62, 40), (34, 40))
    return MINT, [(join(pouch, neck), BERRY), (shade(join(pouch, neck), 60), mix(BERRY, INK, .4)), (box(30, 35, 36, 8, 4), YELLOW),
                  (join(bar((62, 39), (74, 52), 4.5), bar((62, 39), (66, 56), 4.5)), YELLOW), (oval(44, 70, 13), YELLOW), (oval(44, 70, 6), mix(YELLOW, ORANGE, .6))]


def outgoing():
    machine, note = box(7, 9, 82, 44, 11), box(22, 42, 52, 46, (0, 0, 5, 5))
    return SKY, [(machine, DEEP), (shade(machine, 62), mix(DEEP, INK, .38)), (box(17, 17, 38, 13, 4), WHITE), (join(oval(66, 23.5, 4), oval(77, 23.5, 4)), YELLOW),
                 (box(13, 37, 70, 10, 5), INK), (note, TEAL), (shade(note, 56), mix(TEAL, INK, .3)),
                 (join(oval(48, 65, 11), box(28, 51, 8, 5, 2.5), box(60, 76, 8, 5, 2.5)), mix(TEAL, MINT, .75))]


def goal():
    spin = lambda p: turn(p, ANGLE, 46, 52)
    rings = [oval(46, 52, r) for r in (35, 25, 15, 6)]
    return SKY, [(rings[0], DEEP), (rings[1], WHITE), (rings[2], ORANGE), (spin(box(43.5, 13, 5, 39, 2)), INK), (spin(poly((46, 22), (37, 14), (37, 2), (46, 9), (55, 2), (55, 14))), RED)]


def together():
    jar = join(box(18, 32, 60, 56, 17), box(26, 24, 44, 16, 0))
    inside = lambda path: keep(path, box(24, 38, 48, 44, 12))
    parts = [(jar, WHITE), (shade(jar, 66), mix(WHITE, BLUE, .24)), (box(22, 12, 52, 14, 5), INK)]
    for x, y in ((56, 60), (35, 63), (69, 75), (49, 77), (28, 82)):
        parts += [(inside(oval(x, y, 13)), mix(YELLOW, ORANGE, .55)), (inside(oval(x, y, 10)), YELLOW)]
    return BLUE, parts


def cap():
    blade = poly((44, 58), (52, 58), (56, 6), (46, 12))
    grip = lambda x, end: join(bar((48, 54), (end, 66), 9), cut(oval(x, 76, 15, 14), oval(x, 76, 7.5, 6.5)))
    return SKY, [(turn(blade, -ANGLE, 48, 52), INK), (turn(blade, ANGLE, 48, 52), mix(INK, WHITE, .34)), (grip(37, 42), RED), (grip(59, 54), mix(RED, BERRY, .5)), (oval(48, 53, 3), WHITE)]


def subs():
    spin = lambda p: turn(p, ANGLE)
    body = spin(box(29, -6, 38, 124, 12))
    return MINT, [(body, INK), (spin(box(56, -6, 11, 124, 0)), mix(INK, WHITE, .17)), (spin(oval(42, 16, 5)), RED), (spin(oval(47, 42, 14)), WHITE), (spin(oval(47, 42, 5.5)), INK),
                  (spin(join(oval(40, 68, 4), oval(54, 68, 4))), YELLOW), (spin(join(oval(40, 82, 4), oval(54, 82, 4))), WHITE)]


def bank():
    spin = lambda p: turn(p, -ANGLE / 3)
    cover, up, down = box(12, 8, 72, 80, 8), box(18, 14, 60, 32, 3), box(18, 50, 60, 32, 3)
    rows = [(box(24, y, 14, 5.5, 2.7), box(72 - w, y, w, 5.5, 2.7)) for y, w in ((21, 24), (33, 14), (57, 18), (69, 26))]
    return DEEP, [(spin(cover), YELLOW), (spin(up), mix(WHITE, DEEP, .1)), (spin(down), WHITE), (spin(join(*(day for day, _ in rows))), mix(WHITE, INK, .4)),
                  (spin(join(rows[0][1], rows[3][1])), TEAL), (spin(join(rows[1][1], rows[2][1])), ORANGE)]


def expense():
    body, slip = box(20, 32, 56, 80, 11), box(31, -4, 34, 44)
    keys = join(*(oval(x, y, 4.4) for y in (76, 89) for x in (33, 48)))
    return ORANGE, [(slip, WHITE), (join(box(37, 8, 22, 4.6, 2.3), box(37, 18, 14, 4.6, 2.3)), mix(WHITE, INK, .55)), (body, INK), (shade(body, 64), mix(INK, WHITE, .17)),
                    (box(28, 41, 40, 22, 5), MINT), (keys, WHITE), (join(oval(63, 76, 4.4), oval(63, 89, 4.4)), YELLOW)]


def fixed():
    tall, low = box(16, 14, 34, 100, (4, 4, 0, 0)), box(50, 34, 30, 80, (0, 4, 0, 0))
    pane = lambda x, y: box(x, y, 8, 9, 1.5)
    lit, dark = join(pane(22, 23), pane(35, 39), pane(22, 55), pane(56, 43), pane(67, 59)), join(pane(35, 23), pane(22, 39), pane(35, 55), pane(67, 43), pane(56, 59))
    return NAVY, [(tall, WHITE), (low, SKY), (lit, YELLOW), (dark, mix(NAVY, WHITE, .3)), (box(27, 74, 13, 40, (3, 3, 0, 0)), ORANGE), (box(59, 76, 12, 40, (3, 3, 0, 0)), BLUE)]


def calendar():
    page = box(14, 20, 68, 64, 11)
    day = lambda x, y: box(x, y, 11, 11, 3)
    days = join(day(24, 46), day(42.5, 46), day(61, 46), day(24, 64), day(61, 64))
    return BLUE, [(page, WHITE), (shade(page, 62), mix(WHITE, BLUE, .24)), (box(14, 20, 68, 19, (11, 11, 0, 0)), RED), (join(box(29, 11, 7, 18, 3.5), box(60, 11, 7, 18, 3.5)), INK),
                  (days, mix(WHITE, INK, .35)), (day(42.5, 64), ORANGE)]


def task():
    board, sheet = box(17, 16, 62, 74, 9), box(25, 27, 46, 56, 3)
    tick = lambda y: join(bar((32, y), (36, y + 4.5), 4.4), bar((36, y + 4.5), along(36, y + 4.5, 12), 4.4))
    return NAVY, [(board, KRAFT), (shade(board, 60), mix(KRAFT, BROWN, .3)), (sheet, WHITE), (box(34, 9, 28, 17, 6), ORANGE), (join(tick(43), tick(64)), TEAL),
                  (join(box(49, 42, 16, 5, 2.5), box(49, 63, 16, 5, 2.5)), mix(WHITE, INK, .4))]


def bell():
    spin = lambda p: turn(p, ANGLE * .6, 48, 40)
    dome = curve((48, 14), ((66, 14), (72, 28), (72, 44)), ((72, 58), (76, 64), (82, 70)), (14, 70), ((20, 64), (24, 58), (24, 44)), ((24, 28), (30, 14), (48, 14)))
    return DEEP, [(spin(oval(48, 74, 10)), WHITE), (spin(join(box(43, 5, 10, 14, 5), dome)), YELLOW), (shade(spin(dome), 52), mix(YELLOW, ORANGE, .6)), (spin(box(10, 65, 76, 8, 4)), YELLOW)]


def lock():
    shackle = cut(join(oval(48, 34, 20), box(28, 34, 40, 20)), join(oval(48, 34, 11), box(37, 34, 22, 20)))
    body = box(17, 42, 62, 46, 11)
    return NAVY, [(shackle, WHITE), (body, YELLOW), (shade(body, 56), mix(YELLOW, ORANGE, .6)), (join(oval(48, 61, 6.5), box(45, 62, 6, 15, 3)), INK)]


def history():
    face = oval(48, 48, 27)
    return GRAY, [(oval(48, 48, 36), INK), (face, WHITE), (shade(face, 58), mix(WHITE, GRAY, .26)), (join(bar((48, 48), along(48, 48, 18), 6), bar((48, 48), (61, 55), 6)), INK), (oval(48, 48, 5), ORANGE)]


def guide():
    return TEAL, [(box(44, 8, 9, 100, 3), KRAFT), (poly((20, 17), (70, 17), (84, 29), (70, 41), (20, 41)), YELLOW), (poly((76, 49), (28, 49), (14, 61), (28, 73), (76, 73)), WHITE),
                  (box(30, 26.5, 32, 5, 2.5), INK), (box(36, 58.5, 30, 5, 2.5), mix(WHITE, INK, .55))]


def done():
    disk = oval(48, 48, 34)
    return TEAL, [(disk, WHITE), (shade(disk, 64), mix(WHITE, TEAL, .24)), (join(bar((33, 50), (44, 62), 10), bar((44, 62), along(44, 62, 32), 10)), TEAL)]


def gift():
    body, lid = box(17, 48, 62, 50, (0, 0, 6, 6)), box(12, 34, 72, 17, 5)
    loop = cut(oval(0, 0, 15, 9), oval(0, 0, 7, 3.6))
    bow = join(turn(move(loop, 34, 24), ANGLE, 34, 24), turn(move(loop, 62, 24), -ANGLE, 62, 24))
    return PINK, [(bow, YELLOW), (body, BERRY), (shade(body, 60), mix(BERRY, INK, .4)), (lid, BERRY), (box(41, 34, 14, 64), YELLOW), (box(12, 49, 72, 3), mix(BERRY, INK, .4)), (box(41, 49, 14, 3), mix(YELLOW, ORANGE, .6))]


def chat():
    back = join(box(38, 44, 50, 36, 15), poly((74, 70), (86, 70), (86, 90)))
    front = join(box(8, 16, 66, 46, 18), poly((14, 46), (34, 58), (13, 74)))
    return BLUE, [(back, MINT), (front, WHITE), (shade(front, 58), mix(WHITE, BLUE, .24)), (join(*(oval(x, 39, 5) for x in (26, 41, 56))), INK)]


def space():
    back, front = join(box(10, 22, 34, 24, 7), box(10, 30, 76, 50, 8)), box(10, 44, 76, 40, 9)
    return BERRY, [(back, mix(YELLOW, ORANGE, .6)), (turn(box(20, 26, 54, 40, 4), -5), WHITE), (front, YELLOW), (shade(front, 62), mix(YELLOW, ORANGE, .35)), (box(20, 68, 22, 6, 3), INK)]


def storage():
    body = box(17, 9, 62, 78, 9)
    drawers = [box(24, y, 48, 19, 4) for y in (16, 39, 62)]
    return MINT, [(join(box(23, 82, 10, 9, 2), box(63, 82, 10, 9, 2)), INK), (body, DEEP), (shade(body, 62), mix(DEEP, INK, .38)), (join(drawers[0], drawers[2]), BLUE), (drawers[1], YELLOW),
                  (join(*(box(39, y, 18, 5.5, 2.7) for y in (22.5, 68.5))), WHITE), (box(39, 45.5, 18, 5.5, 2.7), INK)]


def sample():
    folds = poly((8, 30), (34, 22), (34, 82), (8, 90)), poly((34, 22), (62, 30), (62, 90), (34, 82)), poly((62, 30), (88, 22), (88, 82), (62, 90))
    pin = join(oval(56, 30, 17), poly((41, 38), (71, 38), (56, 62)))
    return ORANGE, [(join(folds[0], folds[2]), WHITE), (folds[1], MINT), (bar((18, 74), (34, 62), 5, False), BLUE), (bar((34, 62), (54, 66), 5, False), BLUE), (pin, DEEP), (oval(56, 30, 7), WHITE)]


def search():
    grip = bar(along(57, 40, -34), along(57, 40, -56), 13)
    return YELLOW, [(bar(along(57, 40, -24), along(57, 40, -36), 7), INK), (grip, BROWN), (oval(57, 40, 30), INK), (oval(57, 40, 21), WHITE), (shade(oval(57, 40, 21), 58), SKY)]


def detect():
    phone, glass, alert = box(20, 8, 56, 106, 12), box(26, 14, 44, 100, 7), box(8, 32, 80, 28, 10)
    return SKY, [(phone, INK), (glass, BLUE), (shade(glass, 52), DEEP), (alert, WHITE), (oval(23, 46, 8), ORANGE), (box(37, 38, 40, 5.5, 2.7), mix(WHITE, INK, .55)), (box(37, 48.5, 26, 5.5, 2.7), mix(WHITE, INK, .35))]


def paste():
    spin = lambda p: turn(p, -7)
    note = cut(box(17, 24, 62, 62, 4), poly((80, 66), (80, 87), (59, 87)))
    lines = join(box(27, 45, 42, 6, 3), box(27, 57, 32, 6, 3), box(27, 69, 22, 6, 3))
    return BERRY, [(spin(note), YELLOW), (spin(poly((79, 67), (60, 86), (62, 67))), mix(YELLOW, ORANGE, .6)), (spin(lines), INK), (turn(box(32, 13, 34, 18, 2), 6), MINT)]
