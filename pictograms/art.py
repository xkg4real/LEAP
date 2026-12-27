"""카테고리 픽토그램 34개. 규칙은 README.md의 '그리는 규칙'에 있다."""
from shapes import ANGLE, along, bar, beyond, box, curve, cut, join, keep, move, oval, poly, shade, turn

BLUE, NAVY, ORANGE, TEAL, YELLOW = "#257DE0", "#16335B", "#EF6A2C", "#00735C", "#F5B31C"
PINK, SKY, MINT, BERRY, GRAY = "#F08FB4", "#CFE3FF", "#C6EBDD", "#8E2B4F", "#66758A"
WHITE, INK, DEEP, RED, KRAFT, BROWN = "#FFFFFF", "#12243B", "#1055BF", "#D93F2B", "#D79A5B", "#5A3220"


def mix(a, b, t):
    """a에 b를 t만큼 섞은 색. 그림자는 타일 색을 섞어 만든다."""
    p, q = ([int(c[i:i + 2], 16) for i in (1, 3, 5)] for c in (a, b))
    return "#" + "".join(f"{round(x + (y - x) * t):02X}" for x, y in zip(p, q))


def ai():
    head, ears = box(17, 36, 62, 74, 15), join(box(5, 54, 9, 22, 4.5), box(82, 54, 9, 22, 4.5))
    tip = along(48, 34, 16)
    return BLUE, [(bar((48, 38), tip, 5), INK), (oval(*tip, 7.5), YELLOW), (ears, INK), (head, WHITE),
                  (shade(head, 54), mix(WHITE, BLUE, .24)), (join(oval(35, 58, 7.5), oval(61, 58, 7.5)), INK),
                  (box(35, 76, 26, 6.5, 3.2), INK)]


def video():
    body, screen = box(10, 30, 76, 50, 13), box(18, 38, 48, 34, 8)
    return NAVY, [(join(bar((46, 32), (32, 13), 4.6), bar((46, 32), along(46, 32, 21), 4.6)), WHITE),
                  (join(bar((26, 78), (22, 88), 7), bar((70, 78), (74, 88), 7)), WHITE), (body, ORANGE),
                  (screen, SKY), (shade(screen, 40), WHITE), (join(oval(76, 46, 4), oval(76, 58, 4)), NAVY)]


def music():
    band = cut(oval(48, 50, 35), oval(48, 50, 26), box(0, 50, 96, 60))
    cups = join(box(7, 47, 20, 38, 10), box(69, 47, 20, 38, 10))
    pads = join(box(24, 50, 11, 32, 5), box(61, 50, 11, 32, 5))
    dots = join(bar(along(17, 66, -6), along(17, 66, 6), 5), bar(along(79, 66, -6), along(79, 66, 6), 5))
    return PINK, [(join(band, box(13, 49, 9, 8), box(74, 49, 9, 8)), INK), (pads, WHITE), (cups, INK), (dots, YELLOW)]


def book():
    left = curve((48, 36), ((40, 25), (24, 22), (8, 26)), (8, 100), (48, 100))
    right = curve((48, 36), ((56, 25), (72, 22), (88, 26)), (88, 100), (48, 100))
    lines = join(bar((19, 44), (36, 47), 4.4), bar((19, 57), (36, 60), 4.4), bar((19, 70), (30, 72), 4.4))
    return TEAL, [(left, WHITE), (right, mix(WHITE, TEAL, .26)), (lines, mix(WHITE, TEAL, .6)),
                  (poly((61, 20), (75, 18), (75, 62), (68, 54), (61, 62)), ORANGE)]


def game():
    pad = join(box(8, 26, 80, 40, 20), bar((21, 48), (15, 76), 23), bar((75, 48), (81, 76), 23))
    cross = join(box(19, 41.5, 22, 8, 2.4), box(26, 34.5, 8, 22, 2.4))
    a, b = (62, 53), along(62, 53, 16)
    return ORANGE, [(pad, INK), (shade(pad, 60), mix(INK, WHITE, .16)), (cross, WHITE), (oval(*a, 5.6), YELLOW), (oval(*b, 5.6), ORANGE)]


def ticket():
    whole = cut(box(3, 27, 90, 42, 7), oval(62, 27, 6.5), oval(62, 69, 6.5))
    stub = keep(whole, box(62, 0, 60, 96))
    marks = join(box(15, 38, 32, 6, 3), box(15, 52, 20, 6, 3))
    holes = join(*(oval(62, y, 1.9) for y in (40, 48, 56)))
    spin = lambda p: turn(p, -ANGLE)
    return YELLOW, [(spin(whole), INK), (spin(stub), RED), (spin(marks), WHITE), (spin(holes), YELLOW)]


def cloud():
    disk = curve((22, 14), (68, 14), (82, 28), (82, 74), ((82, 79), (79, 82), (74, 82)), (22, 82), ((17, 82), (14, 79), (14, 74)),
                 (14, 22), ((14, 17), (17, 14), (22, 14)))
    return SKY, [(disk, DEEP), (shade(disk, 58), mix(DEEP, INK, .38)), (box(29, 14, 34, 22, (0, 0, 4, 4)), WHITE),
                 (box(49, 18, 8, 13, 2), DEEP), (box(24, 46, 48, 36, (5, 5, 0, 0)), WHITE),
                 (join(box(31, 54, 34, 5, 2.5), box(31, 65, 22, 5, 2.5)), ORANGE)]


def shopping():
    bag = poly((19, 37), (77, 37), (85, 104), (11, 104))
    handle = join(cut(oval(48, 36, 18), oval(48, 36, 12), box(0, 36, 96, 40)), box(30, 35.9, 6, 13, (0, 0, 3, 3)), box(60, 35.9, 6, 13, (0, 0, 3, 3)))
    tag = turn(cut(poly((58, 58), (64, 50), (70, 58), (70, 80), (58, 80)), oval(64, 58, 2.2)), -ANGLE, 64, 48)
    return BERRY, [(bag, WHITE), (shade(bag, 58), mix(WHITE, BERRY, .22)), (handle, INK), (tag, YELLOW)]


def grocery():
    stalk = (52, 60)
    neck = along(*stalk, 28)
    bag = poly((14, 50), (22, 44), (30, 50), (39, 44), (48, 50), (57, 44), (66, 50), (74, 44), (82, 50), (78, 104), (18, 104))
    leaves = join(bar(neck, (55, 9), 9), bar(neck, along(*neck, 33), 9), bar(neck, (88, 23), 9))
    return NAVY, [(leaves, "#35B58C"), (bar(stalk, neck, 12), WHITE), (oval(31, 43, 14), RED), (bar((31, 32), along(31, 32, 5), 4), "#35B58C"),
                  (bag, KRAFT), (shade(bag, 56), mix(KRAFT, BROWN, .3))]


def convenience():
    rice = join(poly((48, 27), (82, 78), (14, 78)), bar((48, 27), (80, 76), 20), bar((48, 27), (16, 76), 20), bar((16, 76), (80, 76), 20))
    wrap = keep(rice, box(30, 50, 36, 50, (3, 3, 0, 0)))
    return TEAL, [(rice, WHITE), (shade(rice, 62), mix(WHITE, TEAL, .24)), (wrap, INK), (oval(48, 36, 6), RED)]


def cafe():
    cup = poly((22, 35), (74, 35), (67, 104), (29, 104))
    drink = poly((28.6, 48), (67.4, 48), (61.5, 104), (34.5, 104))
    ice = join(turn(box(33, 50, 14, 14, 3), 14, 40, 57), turn(box(48, 58, 13, 13, 3), -ANGLE, 54, 64))
    return ORANGE, [(bar((52, 30), along(52, 30, 24), 6.5), INK), (cup, WHITE), (drink, BROWN),
                    (shade(drink, 55), mix(BROWN, INK, .5)), (ice, mix(WHITE, BROWN, .22)), (box(17, 27, 62, 10, 5), WHITE)]


def dining():
    pot = curve((10, 52), (86, 52), ((86, 78), (74, 102), (48, 102)), ((22, 102), (10, 78), (10, 52)))
    steam = join(*(bar((x, y), along(x, y, n), 6) for x, y, n in ((30, 34, 14), (45, 34, 22), (60, 34, 14))))
    leek = join(*(cut(oval(x, y, 4.4, 2.7), oval(x, y, 1.7, 1)) for x, y in ((34, 53), (46, 57), (60, 52))))
    return YELLOW, [(steam, WHITE), (join(box(2, 56, 14, 10, 5), box(80, 56, 14, 10, 5)), INK), (pot, INK),
                    (shade(pot, 62), mix(INK, WHITE, .17)), (oval(48, 53, 38, 11.5), mix(INK, WHITE, .17)), (oval(48, 54, 31.5, 8), RED), (leek, MINT)]


def delivery():
    bag = join(box(12, 46, 72, 60, 18), curve((22, 52), ((34, 50), (42, 44), (44, 36)), (52, 36), ((54, 44), (62, 50), (74, 52))))
    loop = cut(oval(0, 0, 9.5, 15), oval(0, 1.5, 4, 8.5))
    loops = join(turn(move(loop, 34, 21), -42, 34, 21), turn(move(loop, 62, 21), 42, 62, 21))
    folds = join(*(bar(p, q, 3) for p, q in (((46, 43), (39, 52)), ((50, 43), (57, 52)))))
    slip = turn(poly((32, 60), (64, 60), (64, 104), (32, 104)), -7, 48, 78)
    ink = turn(join(box(38, 67, 20, 4.8, 2.4), box(38, 76, 13, 4.8, 2.4)), -7, 48, 78)
    tint = mix(WHITE, BLUE, .24)
    return BLUE, [(loops, WHITE), (bag, WHITE), (shade(bag, 66), tint), (folds, mix(WHITE, BLUE, .5)), (box(40, 30, 16, 10, 5), mix(WHITE, BLUE, .5)), (slip, YELLOW), (ink, INK)]


def fashion():
    body = curve((12, 104), (12, 54), ((12, 42), (22, 38), (33, 34)), (48, 52), (63, 34), ((74, 38), (84, 42), (84, 54)), (84, 104))
    return SKY, [(poly((33, 21), (63, 21), (60, 38), (48, 50), (36, 38)), INK), (body, BLUE), (shade(body, 60), DEEP),
                 (poly((33, 19), (48, 48), (36, 62), (22, 32)), WHITE), (poly((63, 19), (48, 48), (60, 62), (74, 32)), mix(WHITE, BLUE, .24)),
                 (join(oval(48, 64, 3.2), oval(48, 79, 3.2)), WHITE)]


def beauty():
    stick = curve((35, 56), (35, 30), ((35, 22), (48, 13), (61, 10)), (61, 56))
    case = box(27, 62, 42, 44, (5, 5, 0, 0))
    return PINK, [(stick, RED), (shade(stick, 52), mix(RED, INK, .32)), (box(32, 47, 32, 17, 2), YELLOW), (case, INK), (shade(case, 58), mix(INK, WHITE, .17))]


def home():
    back = box(19, 18, 58, 56, 17)
    seat = box(25, 50, 46, 20, 8)
    arms = join(box(7, 42, 21, 38, 10), box(68, 42, 21, 38, 10))
    return NAVY, [(join(bar((21, 78), (18, 89), 6), bar((75, 78), (78, 89), 6)), WHITE), (back, mix(YELLOW, ORANGE, .55)), (shade(back, 54), ORANGE),
                  (box(20, 62, 56, 18, 3), mix(YELLOW, ORANGE, .3)), (seat, mix(YELLOW, WHITE, .62)), (arms, YELLOW)]


def electronics():
    spin = lambda p: turn(p, ANGLE)
    plug = join(box(26, 36, 44, 24, 8), curve((26, 52), (70, 52), ((70, 68), (60, 74), (55, 76)), (41, 76), ((36, 74), (26, 68), (26, 52))))
    return BLUE, [(spin(join(box(34, 12, 7.5, 28, 3.7), box(54.5, 12, 7.5, 28, 3.7))), INK), (spin(box(43, 72, 10, 60, 3)), YELLOW),
                  (spin(plug), WHITE), (shade(spin(plug), 54), mix(WHITE, BLUE, .24)), (spin(box(36, 47, 24, 6, 3)), INK)]


def kids():
    body = curve((10, 58), ((20, 66), (30, 60), (40, 58)), ((58, 54), (84, 54), (84, 74)), ((84, 92), (68, 98), (46, 98)), ((22, 98), (10, 82), (10, 58)))
    head, wing = oval(60, 36, 20), curve((34, 70), ((44, 64), (60, 64), (64, 72)), ((60, 84), (42, 84), (34, 70)))
    beak = curve((76, 34), ((82, 32), (90, 34), (92, 38)), ((88, 44), (80, 45), (76, 43)))
    pond = curve((-2, 84), ((10, 78), (20, 78), (32, 84)), ((44, 90), (54, 90), (66, 84)), ((78, 78), (88, 78), (98, 84)), (98, 100), (-2, 100))
    return MINT, [(beak, ORANGE), (body, YELLOW), (head, YELLOW), (wing, mix(YELLOW, ORANGE, .5)), (oval(65, 32, 3.6), INK), (pond, BLUE)]


def pet():
    head = curve((24, 40), ((24, 24), (36, 18), (48, 18)), ((60, 18), (72, 24), (72, 40)), ((72, 60), (80, 66), (80, 82)), ((80, 96), (64, 104), (48, 104)),
                 ((32, 104), (16, 96), (16, 82)), ((16, 66), (24, 60), (24, 40)))
    left = curve((30, 21), ((18, 18), (6, 30), (6, 50)), ((6, 60), (16, 64), (21, 56)), ((25, 48), (28, 34), (30, 21)))
    right = curve((66, 21), ((78, 18), (90, 30), (90, 50)), ((90, 60), (80, 64), (75, 56)), ((71, 48), (68, 34), (66, 21)))
    nose = curve((39, 62), ((42, 58), (54, 58), (57, 62)), ((58, 68), (52, 73), (48, 73)), ((44, 73), (38, 68), (39, 62)))
    return ORANGE, [(head, WHITE), (keep(head, oval(64, 42, 15, 19)), mix(BROWN, ORANGE, .28)), (join(left, right), BROWN), (join(oval(36, 46, 4.4), oval(61, 46, 4.4)), INK),
                    (nose, INK), (curve((42, 80), (56, 80), ((57, 92), (54, 97), (49, 97)), ((44, 97), (41, 92), (42, 80))), PINK)]


def hobby():
    spin = lambda p: turn(p, ANGLE, 40, 72)
    line = cut(curve((10, 82), ((22, 70), (30, 94), (44, 84)), ((56, 76), (64, 88), (76, 82)), (77, 87), ((64, 94), (56, 82), (45, 90)), ((29, 100), (22, 78), (13, 87))))
    return DEEP, [(line, WHITE), (spin(box(28, -30, 24, 80, 0)), YELLOW), (spin(box(44, -30, 8, 80, 0)), mix(YELLOW, ORANGE, .6)),
                  (spin(poly((28, 50), (52, 50), (43, 70), (37, 70))), mix(WHITE, KRAFT, .35)), (spin(poly((36, 67.5), (44, 67.5), (40, 77))), INK)]


def sports():
    spin = lambda p: turn(p, -ANGLE)
    grip = box(24, 43.5, 48, 9, 2)
    near = join(box(19, 22, 14, 52, 6), box(63, 22, 14, 52, 6))
    far = join(box(6, 31, 11, 34, 5), box(79, 31, 11, 34, 5))
    return NAVY, [(spin(grip), WHITE), (spin(near), ORANGE), (spin(far), YELLOW), (spin(join(box(27, 22, 6, 52, (0, 6, 6, 0)), box(71, 22, 6, 52, (0, 6, 6, 0)))), mix(ORANGE, NAVY, .35))]


def transit():
    body, glass = box(16, 14, 64, 92, (16, 16, 0, 0)), box(23, 31, 50, 29, 6)
    return BLUE, [(join(box(6, 34, 7, 20, 3.5), box(83, 34, 7, 20, 3.5)), INK), (body, YELLOW), (glass, INK),
                  (keep(glass, beyond(34), cut(box(-100, -100, 300, 300), beyond(47))), mix(INK, WHITE, .3)), (box(31, 20, 34, 6.5, 3.2), WHITE),
                  (join(oval(29, 73, 5.5), oval(67, 73, 5.5)), WHITE), (box(41, 70, 14, 6, 3), INK), (box(16, 86, 64, 14, 0), INK)]


def car():
    roof = curve((26, 46), (32, 27), ((34, 21), (38, 19), (43, 19)), (53, 19), ((58, 19), (62, 21), (64, 27)), (70, 46))
    glass = curve((32, 45), (37, 29), ((38, 26), (40, 25), (43, 25)), (53, 25), ((56, 25), (58, 26), (59, 29)), (64, 45))
    body = box(10, 43, 76, 36, 13)
    return SKY, [(join(box(17, 72, 14, 18, 5), box(65, 72, 14, 18, 5)), INK), (join(roof, body), ORANGE), (glass, INK),
                 (keep(glass, beyond(35), cut(box(-100, -100, 300, 300), beyond(44))), mix(INK, WHITE, .34)),
                 (shade(body, 66), mix(ORANGE, RED, .55)), (join(oval(24, 58, 6), oval(72, 58, 6)), WHITE), (box(37, 60, 22, 9, 3), WHITE)]


def travel():
    spin = lambda p: turn(p, ANGLE + 14, 48, 48)
    hull = curve((48, 4), ((54, 8), (56, 18), (56, 28)), (56, 84), ((56, 90), (40, 90), (40, 84)), (40, 28), ((40, 18), (42, 8), (48, 4)))
    wings = poly((40, 34), (56, 34), (94, 60), (94, 68), (56, 58), (40, 58), (2, 68), (2, 60))
    tail = poly((42, 74), (54, 74), (68, 86), (68, 92), (48, 87), (28, 92), (28, 86))
    return BLUE, [(spin(wings), WHITE), (spin(keep(wings, box(48, 0, 60, 96))), mix(WHITE, BLUE, .26)), (spin(tail), YELLOW), (spin(hull), WHITE), (spin(box(43, 15, 10, 6, 3)), INK)]


def health():
    spin = lambda p: turn(p, ANGLE, 44, 48)
    pill = box(28, 6, 32, 84, 16)
    tablet = oval(73, 72, 15)
    gloss = box(34, 16, 6, 24, 3)
    return MINT, [(spin(pill), WHITE), (spin(keep(pill, box(0, 48, 96, 60))), TEAL), (spin(gloss), MINT), (oval(73, 72, 18), MINT), (tablet, ORANGE),
                  (bar(along(73, 72, -7), along(73, 72, 7), 4), WHITE)]


def wash():
    drum = oval(48, 56, 27)
    water = keep(drum, turn(curve((0, 58), ((16, 50), (32, 50), (48, 58)), ((64, 66), (80, 66), (96, 58)), (96, 120), (0, 120)), -ANGLE * .6))
    return SKY, [(oval(48, 56, 38), WHITE), (oval(48, 56, 33), INK), (drum, mix(INK, BLUE, .4)), (water, BLUE), (join(oval(38, 44, 4), oval(50, 38, 2.8)), WHITE),
                 (keep(drum, turn(box(44, 60, 22, 12, 5), -ANGLE, 55, 66)), ORANGE), (box(60, 7, 18, 6, 3), INK), (oval(26, 10, 4), ORANGE)]


def telecom():
    card = curve((26, 10), (60, 10), (80, 30), (80, 80), ((80, 84), (77, 87), (73, 87)), (23, 87), ((19, 87), (16, 84), (16, 80)), (16, 20), ((16, 14), (20, 10), (26, 10)))
    chip = box(28, 42, 40, 32, 7)
    gaps = join(box(28, 56.4, 13, 3.2), box(55, 56.4, 13, 3.2), box(46.4, 42, 3.2, 9), box(46.4, 65, 3.2, 9), cut(box(39.4, 49.4, 17.2, 17.2, 5), box(42.6, 52.6, 10.8, 10.8, 3)))
    return BERRY, [(card, WHITE), (shade(card, 62), mix(WHITE, BERRY, .22)), (cut(chip, gaps), mix(YELLOW, ORANGE, .25))]


def utility():
    bulb = join(oval(48, 58, 26), curve((37, 24), (59, 24), ((59, 34), (66, 38), (70, 44)), (26, 44), ((30, 38), (37, 34), (37, 24))))
    rays = join(bar((12, 58), (8, 58), 5), bar((84, 58), (88, 58), 5), bar((23, 84), (20, 87), 5), bar((73, 84), (76, 87), 5))
    return NAVY, [(box(45, -4, 6, 12), WHITE), (box(35, 6, 26, 16, 4), WHITE), (box(35, 12, 26, 3.4), NAVY), (bulb, YELLOW), (shade(bulb, 55), mix(YELLOW, ORANGE, .6)), (rays, YELLOW)]


def insurance():
    dome = cut(oval(48, 52, 40), box(0, 52, 96, 60))
    scallop = join(*(oval(x, 53, 10, 6.5) for x in (18, 38, 58, 78)))
    top = cut(dome, scallop)
    panel = cut(keep(oval(48, 52, 20, 40), box(0, 0, 96, 52)), scallop)
    stem = join(box(45.4, 40, 5.2, 40, 2.6), cut(oval(55.4, 79, 10), oval(55.4, 79, 4.8), box(0, 0, 96, 79)))
    rain = join(*(bar((x, y), along(x, y, 7), 3.8) for x, y in ((12, 26), (24, 12), (76, 12), (86, 26))))
    return DEEP, [(rain, mix(SKY, BLUE, .3)), (stem, WHITE), (bar((48, 13), (48, 9), 5), WHITE), (top, YELLOW), (panel, WHITE)]


def finance():
    note = turn(box(20, 8, 62, 44, 6), 10, 48, 30)
    coin = oval(42, 62, 31)
    face = oval(42, 62, 23)
    return TEAL, [(note, WHITE), (turn(oval(56, 28, 9), 10, 48, 30), mix(WHITE, TEAL, .45)), (oval(42, 62, 34.5), TEAL), (coin, YELLOW), (face, mix(YELLOW, ORANGE, .5)),
                  (keep(face, beyond(36), cut(box(-100, -100, 300, 300), beyond(47))), YELLOW)]


def education():
    board = poly((48, 18), (94, 40), (48, 62), (2, 40))
    base = curve((22, 46), (74, 46), (74, 70), ((66, 80), (30, 80), (22, 70)))
    return ORANGE, [(base, mix(INK, WHITE, .2)), (board, INK), (bar((48, 40), (82, 50), 4), YELLOW), (bar((82, 50), (82, 68), 4), YELLOW), (box(77, 66, 10, 18, (4, 4, 1, 1)), YELLOW)]


def giving():
    letter = box(9, 26, 78, 56, 8)
    heart = curve((48, 72), ((34, 62), (32, 55), (32, 51)), ((32, 43), (44, 41), (48, 49)), ((52, 41), (64, 43), (64, 51)), ((64, 55), (62, 62), (48, 72)))
    flap = curve((13, 27), (83, 27), (54, 55), ((50, 58), (46, 58), (42, 55)))
    return BERRY, [(letter, WHITE), (shade(letter, 70), mix(WHITE, BERRY, .2)), (flap, PINK), (heart, RED)]


def business():
    case, low = box(8, 34, 80, 70, 10), box(8, 60, 80, 44)
    handle = cut(box(30, 16, 36, 30, 9), box(37, 23, 22, 30, 4))
    return YELLOW, [(handle, INK), (case, BROWN), (low, mix(BROWN, INK, .5)), (box(8, 57, 80, 4), YELLOW), (box(40, 50, 16, 18, 4), WHITE), (box(45.5, 56, 5, 7, 2.5), INK)]


def other():
    zig = [(20, 74), (27, 82), (34, 74), (41, 82), (48, 74), (55, 82), (62, 74), (69, 82), (76, 74)]
    slip = poly((20, -4), *zig, (76, -4))
    rows = join(box(30, 18, 24, 5.4, 2.7), box(30, 32, 36, 5.4, 2.7), box(30, 46, 16, 5.4, 2.7))
    return GRAY, [(slip, WHITE), (shade(slip, 62), mix(WHITE, GRAY, .26)), (rows, mix(WHITE, INK, .55)), (box(52, 46, 14, 5.4, 2.7), ORANGE)]
