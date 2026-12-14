#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Generates the line-icon set (VectorDrawable XML, 24x24 grid, stroke style), the launcher icon and the colours.
Every path is syntax-checked with a validator that mirrors the SVG/Android path grammar, so a typo can never crash
the inflation of a drawable on a device."""
import os, re, sys

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'app', 'res')


def g(v):
    return f"{v:g}"


def poly(*pts, close=False):
    return 'M' + 'L'.join(f"{g(x)},{g(y)}" for x, y in pts) + ('z' if close else '')


def line(x1, y1, x2, y2):
    return f"M{g(x1)},{g(y1)}L{g(x2)},{g(y2)}"


def circ(cx, cy, r):
    return f"M{g(cx - r)},{g(cy)}a{g(r)},{g(r)} 0 1,0 {g(2 * r)},0a{g(r)},{g(r)} 0 1,0 {g(-2 * r)},0z"


def rr(x, y, w, h, r):
    return (f"M{g(x + r)},{g(y)}h{g(w - 2 * r)}a{g(r)},{g(r)} 0 0,1 {g(r)},{g(r)}v{g(h - 2 * r)}a{g(r)},{g(r)} 0 0,1 {g(-r)},{g(r)}"
            f"h{g(-(w - 2 * r))}a{g(r)},{g(r)} 0 0,1 {g(-r)},{g(-r)}v{g(-(h - 2 * r))}a{g(r)},{g(r)} 0 0,1 {g(r)},{g(-r)}z")


HEART = "M20.84,4.61a5.5,5.5 0 0,0 -7.78,0L12,5.67l-1.06,-1.06a5.5,5.5 0 0,0 -7.78,7.78l1.06,1.06L12,21.23l7.78,-7.78 1.06,-1.06a5.5,5.5 0 0,0 0,-7.78z"
ICONS = {
    # ---- interface
    'search': [circ(11, 11, 7), line(16.2, 16.2, 21, 21)],
    'close': [line(6, 6, 18, 18), line(18, 6, 6, 18)],
    'arrow_right': [line(5, 12, 19, 12), poly((13, 6), (19, 12), (13, 18))],
    'arrow_left': [line(19, 12, 5, 12), poly((11, 6), (5, 12), (11, 18))],
    'chevron_left': [poly((15, 6), (9, 12), (15, 18))],
    'chevron_right': [poly((9, 6), (15, 12), (9, 18))],
    'chevron_down': [poly((6, 9), (12, 15), (18, 9))],
    'heart': [HEART],
    'phone_call': ["M22,16.92v3a2,2 0 0,1 -2.18,2 19.79,19.79 0 0,1 -8.63,-3.07 19.5,19.5 0 0,1 -6,-6 19.79,19.79 0 0,1 -3.07,-8.67A2,2 0 0,1 4.11,2h3a2,2 0 0,1 2,1.72 12.84,12.84 0 0,0 .7,2.81 2,2 0 0,1 -.45,2.11L8.09,9.91a16,16 0 0,0 6,6l1.27,-1.27a2,2 0 0,1 2.11,-.45 12.84,12.84 0 0,0 2.81,.7A2,2 0 0,1 22,16.92z"],
    'navigation': [poly((3, 11), (22, 2), (13, 21), (11, 13), close=True)],
    'share': [circ(18, 5, 3), circ(6, 12, 3), circ(18, 19, 3), line(8.59, 13.51, 15.42, 17.49), line(15.41, 6.51, 8.59, 10.49)],
    'copy': [rr(9, 9, 13, 13, 2), "M5,15H4a2,2 0 0,1 -2,-2V4a2,2 0 0,1 2,-2h9a2,2 0 0,1 2,2v1"],
    'clock': [circ(12, 12, 10), poly((12, 6), (12, 12), (16, 14))],
    'globe': [circ(12, 12, 10), line(2, 12, 22, 12), "M12,2a15.3,15.3 0 0,1 4,10a15.3,15.3 0 0,1 -4,10a15.3,15.3 0 0,1 -4,-10a15.3,15.3 0 0,1 4,-10z"],
    'pin': ["M21,10c0,7 -9,13 -9,13s-9,-6 -9,-13a9,9 0 0,1 18,0z", circ(12, 10, 3)],
    'locate': [circ(12, 12, 7), line(12, 2, 12, 5), line(12, 19, 12, 22), line(2, 12, 5, 12), line(19, 12, 22, 12), circ(12, 12, 2)],
    'sliders': [line(4, 21, 4, 14), line(4, 10, 4, 3), line(12, 21, 12, 12), line(12, 8, 12, 3), line(20, 21, 20, 16), line(20, 12, 20, 3),
                line(1, 14, 7, 14), line(9, 8, 15, 8), line(17, 16, 23, 16)],
    'sort': [line(4, 6, 20, 6), line(7, 12, 17, 12), line(10, 18, 14, 18)],
    'more': [circ(12, 5, 1), circ(12, 12, 1), circ(12, 19, 1)],
    'moon': ["M21,12.79A9,9 0 1,1 11.21,3a7,7 0 0,0 9.79,9.79z"],
    'sun': [circ(12, 12, 4.5), line(12, 1.5, 12, 3.5), line(12, 20.5, 12, 22.5), line(4.6, 4.6, 6, 6), line(18, 18, 19.4, 19.4),
            line(1.5, 12, 3.5, 12), line(20.5, 12, 22.5, 12), line(4.6, 19.4, 6, 18), line(18, 6, 19.4, 4.6)],
    'trash': [line(3, 6, 21, 6), "M19,6l-1,14a2,2 0 0,1 -2,2H8a2,2 0 0,1 -2,-2L5,6", line(10, 11, 10, 17), line(14, 11, 14, 17),
              "M9,6V4a1,1 0 0,1 1,-1h4a1,1 0 0,1 1,1v2"],
    'history': ["M3,12a9,9 0 1,0 3,-6.7L3,8", poly((3, 3), (3, 8), (8, 8)), poly((12, 7), (12, 12), (15, 14))],
    'check': [poly((20, 6), (9, 17), (4, 12))],
    'info': [circ(12, 12, 10), line(12, 16, 12, 12), line(12, 8, 12, 8.01)],
    'list': [line(8, 6, 21, 6), line(8, 12, 21, 12), line(8, 18, 21, 18), line(3, 6, 3.01, 6), line(3, 12, 3.01, 12), line(3, 18, 3.01, 18)],
    'map': ["M1,6v16l7,-4 8,4 7,-4V2l-7,4 -8,-4 -7,4z", line(8, 2, 8, 18), line(16, 6, 16, 22)],
    'grid': [rr(3, 3, 7, 7, 1), rr(14, 3, 7, 7, 1), rr(3, 14, 7, 7, 1), rr(14, 14, 7, 7, 1)],
    'star': [poly((12, 2), (15.09, 8.26), (22, 9.27), (17, 14.14), (18.18, 21.02), (12, 17.77), (5.82, 21.02), (7, 14.14), (2, 9.27), (8.91, 8.26), close=True)],
    'external': ["M18,13v6a2,2 0 0,1 -2,2H5a2,2 0 0,1 -2,-2V8a2,2 0 0,1 2,-2h6", poly((15, 3), (21, 3), (21, 9)), line(10, 14, 21, 3)],
    'plus': [line(12, 5, 12, 19), line(5, 12, 19, 12)],
    'minus': [line(5, 12, 19, 12)],
    'shield_check': ["M12,22s8,-4 8,-10V5l-8,-3 -8,3v7c0,6 8,10 8,10z", poly((9, 12), (11, 14), (15, 10))],
    # ---- categories
    'restaurant': ["M7,3v7", "M4,3v5a3,3 0 0,0 6,0V3", "M7,11v10", "M17,21V3c-2.2,1.2 -3.5,3.5 -3.5,6.5V13H17"],
    'pizza': ["M12,21L3.5,7.5Q12,2 20.5,7.5z", circ(9.5, 9, 1), circ(14, 10, 1), circ(12, 14.5, 1)],
    'fastfood': ["M4,11a8,6 0 0,1 16,0z", line(3, 14, 21, 14), "M5,17h14a1,1 0 0,1 0,2h-14a1,1 0 0,1 0,-2z"],
    'bakery': ["M5,11a4,4 0 0,1 2,-7h10a4,4 0 0,1 2,7v7a2,2 0 0,1 -2,2H7a2,2 0 0,1 -2,-2z", line(9, 8, 10, 11), line(13, 8, 14, 11)],
    'coffee': ["M4,8h13v6a5,5 0 0,1 -5,5H9a5,5 0 0,1 -5,-5z", "M17,10h2a2,2 0 0,1 0,4h-2", line(8, 2, 8, 5), line(12, 2, 12, 5)],
    'icecream': [poly((7, 13), (12, 22), (17, 13)), "M6.5,13a5.5,5.5 0 1,1 11,0z"],
    'cart': [circ(9, 21, 1), circ(20, 21, 1), "M1,1h4l2.68,13.39a2,2 0 0,0 2,1.61h9.72a2,2 0 0,0 2,-1.61L23,6H6"],
    'meat': [circ(15, 9, 5.5), line(11.2, 12.8, 6, 18), circ(5, 17, 1.4), circ(7, 19, 1.4)],
    'produce': ["M12,7c-3,-3 -8,-1 -8,4 0,5 3,10 6,10 1,0 1.5,-.5 2,-.5s1,.5 2,.5c3,0 6,-5 6,-10 0,-5 -5,-7 -8,-4z", line(12, 7, 12, 4), "M12,4c1,-2 3,-2 4,-2"],
    'deli': ["M3,11L21,6V18H3z", circ(8, 14, 1.2), circ(14, 12, 1), circ(17, 15, 1.2)],
    'candy': [circ(12, 12, 4.5), poly((7.5, 9), (3, 6), (3, 18), (7.5, 15), close=True), poly((16.5, 9), (21, 6), (21, 18), (16.5, 15), close=True)],
    'catering': [line(2, 20, 22, 20), "M5,18a7,7 0 0,1 14,0z", line(12, 11, 12, 9), circ(12, 8, 1)],
    'store': ["M3,9l2,-5h14l2,5", "M3,9a3,3 0 0,0 6,0 3,3 0 0,0 6,0 3,3 0 0,0 6,0", "M4,12v8h16v-8", "M10,20v-5h4v5"],
    'shirt': ["M8,3L3,6l2,4 3,-1v12h8V9l3,1 2,-4 -5,-3c-.5,2 -2.2,3 -4,3S8.5,5 8,3z"],
    'shoe': ["M3,17v-3l5,-1 3,-4 3,3 5,1.5a2.5,2.5 0 0,1 2,2.5V17z", line(3, 19.5, 21, 19.5)],
    'gem': ["M6,3h12l4,6 -10,12L2,9z", line(2, 9, 22, 9), "M10,3L8,9l4,12 4,-12 -2,-6"],
    'book': ["M4,19.5A2.5,2.5 0 0,1 6.5,17H20", "M6.5,2H20v20H6.5A2.5,2.5 0 0,1 4,19.5v-15A2.5,2.5 0 0,1 6.5,2z"],
    'book_open': ["M2,3h6a4,4 0 0,1 4,4v14a3,3 0 0,0 -3,-3H2z", "M22,3h-6a4,4 0 0,0 -4,4v14a3,3 0 0,1 3,-3h7z"],
    'plug': [line(9, 2, 9, 8), line(15, 2, 15, 8), "M6,8h12v4a6,6 0 0,1 -12,0z", line(12, 18, 12, 22)],
    'phone': [rr(7, 2, 10, 20, 2), line(11, 18, 13, 18)],
    'laptop': [rr(4, 5, 16, 11, 1.5), line(2, 19, 22, 19)],
    'sofa': ["M5,11V8a3,3 0 0,1 3,-3h8a3,3 0 0,1 3,3v3", "M3,13a2,2 0 0,1 4,0v2h10v-2a2,2 0 0,1 4,0v5H3z", line(5, 18, 5, 20), line(19, 18, 19, 20)],
    'gift': [poly((20, 12), (20, 22), (4, 22), (4, 12)), "M2,7h20v5H2z", line(12, 22, 12, 7), "M12,7H7.5a2.5,2.5 0 0,1 0,-5C11,2 12,7 12,7z", "M12,7h4.5a2.5,2.5 0 0,0 0,-5C13,2 12,7 12,7z"],
    'toy': [rr(3, 14, 8, 8, 1), rr(13, 14, 8, 8, 1), rr(8, 5, 8, 8, 1)],
    'tools': ["M14.7,6.3a1,1 0 0,0 0,1.4l1.6,1.6a1,1 0 0,0 1.4,0l3.77,-3.77a6,6 0 0,1 -7.94,7.94l-6.91,6.91a2.12,2.12 0 0,1 -3,-3l6.91,-6.91a6,6 0 0,1 7.94,-7.94l-3.76,3.76z"],
    'paw': ["M12,13c-3,0 -5,2.5 -5,4.5 0,1.7 1.5,2.5 3,2.5 1,0 1.5,-.5 2,-.5s1,.5 2,.5c1.5,0 3,-.8 3,-2.5 0,-2 -2,-4.5 -5,-4.5z",
            circ(6.5, 10, 1.6), circ(10, 6.5, 1.6), circ(14, 6.5, 1.6), circ(17.5, 10, 1.6)],
    'bike': [circ(5.5, 17, 3.5), circ(18.5, 17, 3.5), "M5.5,17L9,9h6l3.5,8", line(9, 9, 12, 17), line(14, 5, 17, 5), line(12, 17, 15, 9)],
    'mall': [rr(5, 3, 14, 18, 1), line(9, 7, 11, 7), line(13, 7, 15, 7), line(9, 11, 11, 11), line(13, 11, 15, 11), "M10,21v-5h4v5"],
    'temple': [poly((3, 10), (12, 3), (21, 10), close=True), line(6, 10, 6, 21), line(18, 10, 18, 21), "M9.5,21v-5a2.5,2.5 0 0,1 5,0v5", line(3, 21, 21, 21)],
    'users': ["M17,21v-2a4,4 0 0,0 -4,-4H5a4,4 0 0,0 -4,4v2", circ(9, 7, 4), "M23,21v-2a4,4 0 0,0 -3,-3.87", "M16,3.13a4,4 0 0,1 0,7.75"],
    'leaf': ["M11,20A7,7 0 0,1 9.8,6.1C15.5,5 17,4.48 19,2c1,2 2,4.18 2,8 0,5.5 -4.78,10 -10,10z", "M2,21c0,-3 1.85,-5.36 5.08,-6C9.5,14.52 12,13 13,12"],
    'smile': [circ(12, 12, 10), "M8,14s1.5,2 4,2 4,-2 4,-2", line(9, 9, 9.01, 9), line(15, 9, 15.01, 9)],
    'pencil': ["M17,3a2.83,2.83 0 1,1 4,4L7.5,20.5 2,22l1.5,-5.5z"],
    'graduation': ["M22,10L12,5 2,10l10,5z", "M6,12v5c3,3 9,3 12,0v-5", line(22, 10, 22, 16)],
    'music': ["M9,18V5l12,-2v13", circ(6, 18, 3), circ(18, 16, 3)],
    'car': ["M5,17H3v-5l2,-5h14l2,5v5h-2", circ(7.5, 17, 2), circ(16.5, 17, 2), line(5, 12, 19, 12), line(9.5, 17, 14.5, 17)],
    'medical': [circ(12, 12, 10), line(12, 7, 12, 17), line(7, 12, 17, 12)],
    'tooth': ["M12,5.5c-1.5,-1.5 -5,-2 -6.5,.5S5,11 6.5,14c1,2 1,4.5 2,6 .8,1 1.8,.5 2.2,-1 .3,-1.2 .8,-3 1.3,-3s1,1.8 1.3,3c.4,1.5 1.4,2 2.2,1 1,-1.5 1,-4 2,-6 1.5,-3 2,-6 -.5,-8s-5,-1 -6.5,.5z"],
    'hospital': [rr(4, 3, 16, 18, 1), line(12, 8, 12, 16), line(8, 12, 16, 12)],
    'pill': ["M10.5,20.5l10,-10a4.95,4.95 0 1,0 -7,-7l-10,10a4.95,4.95 0 1,0 7,7z", line(8.5, 8.5, 15.5, 15.5)],
    'eye': ["M1,12s4,-8 11,-8 11,8 11,8 -4,8 -11,8 -11,-8 -11,-8z", circ(12, 12, 3)],
    'pulse': [poly((22, 12), (18, 12), (15, 21), (9, 3), (6, 12), (2, 12))],
    'flask': [line(9, 3, 15, 3), "M10,3v6L4,19a2,2 0 0,0 1.7,3h12.6a2,2 0 0,0 1.7,-3l-6,-10V3", line(7, 15, 17, 15)],
    'scales': [line(12, 3, 12, 21), line(7, 21, 17, 21), line(4, 7, 20, 7), "M7,7l-3.5,7a3.5,3.5 0 0,0 7,0z", "M17,7l-3.5,7a3.5,3.5 0 0,0 7,0z"],
    'calc': [rr(5, 2, 14, 20, 2), rr(8, 5, 8, 4, 1), line(8, 13, 8.01, 13), line(12, 13, 12.01, 13), line(16, 13, 16.01, 13),
             line(8, 17, 8.01, 17), line(12, 17, 12.01, 17), line(16, 17, 16.01, 17)],
    'home': ["M3,9l9,-7 9,7v11a2,2 0 0,1 -2,2H5a2,2 0 0,1 -2,-2z", poly((9, 22), (9, 12), (15, 12), (15, 22))],
    'shield': ["M12,22s8,-4 8,-10V5l-8,-3 -8,3v7c0,6 8,10 8,10z"],
    'bank': [line(3, 21, 21, 21), line(3, 10, 21, 10), poly((5, 6), (12, 3), (19, 6)), line(4, 10, 4, 21), line(20, 10, 20, 21),
             line(8, 14, 8, 17), line(12, 14, 12, 17), line(16, 14, 16, 17)],
    'printer': [poly((6, 9), (6, 2), (18, 2), (18, 9)), "M6,18H4a2,2 0 0,1 -2,-2v-5a2,2 0 0,1 2,-2h16a2,2 0 0,1 2,2v5a2,2 0 0,1 -2,2h-2", "M6,14h12v8H6z"],
    'code': [poly((16, 18), (22, 12), (16, 6)), poly((8, 6), (2, 12), (8, 18))],
    'ruler': ["M21.3,8.7L8.7,21.3a1,1 0 0,1 -1.4,0l-4.6,-4.6a1,1 0 0,1 0,-1.4L15.3,2.7a1,1 0 0,1 1.4,0l4.6,4.6a1,1 0 0,1 0,1.4z",
              line(7.5, 10.5, 9.5, 12.5), line(10.5, 7.5, 12.5, 9.5), line(13.5, 4.5, 15.5, 6.5), line(4.5, 13.5, 6.5, 15.5)],
    'camera': ["M23,19a2,2 0 0,1 -2,2H3a2,2 0 0,1 -2,-2V8a2,2 0 0,1 2,-2h4l2,-3h6l2,3h4a2,2 0 0,1 2,2z", circ(12, 13, 4)],
    'briefcase': [rr(2, 7, 20, 14, 2), "M16,21V5a2,2 0 0,0 -2,-2h-4a2,2 0 0,0 -2,2v16"],
    'bolt': [poly((13, 2), (3, 14), (12, 14), (11, 22), (21, 10), (12, 10), close=True)],
    'droplet': ["M12,2.69l5.66,5.66a8,8 0 1,1 -11.31,0z"],
    'hammer': [poly((12, 3), (21, 12), (17, 16), (8, 7), close=True), line(12.5, 11.5, 4, 20)],
    'snow': [line(12, 2, 12, 22), line(2, 12, 22, 12), line(4.9, 4.9, 19.1, 19.1), line(19.1, 4.9, 4.9, 19.1)],
    'lock': [rr(3, 11, 18, 11, 2), "M7,11V7a5,5 0 0,1 10,0v4"],
    'broom': [line(20, 4, 11.5, 12.5), "M11.5,12.5L9,10C6,11.5 4.5,15 4,20c4.5,0 8.5,-1.5 10.5,-4.5z"],
    'sparkle': ["M12,3l1.8,5.2L19,10l-5.2,1.8L12,17l-1.8,-5.2L5,10l5.2,-1.8z", "M19,16l.7,2L22,19l-2.3,.8L19,22l-.7,-2.2L16,19l2.3,-1z"],
    'window': [rr(3, 3, 18, 18, 2), line(12, 3, 12, 21), line(3, 12, 21, 12)],
    'wrench': ["M14.7,6.3a1,1 0 0,0 0,1.4l1.6,1.6a1,1 0 0,0 1.4,0l3.77,-3.77a6,6 0 0,1 -7.94,7.94l-6.91,6.91a2.12,2.12 0 0,1 -3,-3l6.91,-6.91a6,6 0 0,1 7.94,-7.94l-3.76,3.76z"],
    'fuel': [line(3, 22, 15, 22), "M4,22V4a2,2 0 0,1 2,-2h6a2,2 0 0,1 2,2v18", "M14,13h2a2,2 0 0,1 2,2v2a2,2 0 0,0 4,0V9l-3,-3", line(5, 10, 13, 10)],
    'parking': [rr(3, 3, 18, 18, 3), "M9,17V7h4a3,3 0 0,1 0,6H9"],
    'bus': [rr(4, 3, 16, 15, 2), line(4, 11, 20, 11), line(8, 21, 8, 18), line(16, 21, 16, 18), circ(8, 15, 0.8), circ(16, 15, 0.8)],
    'scissors': [circ(6, 6, 3), circ(6, 18, 3), "M20,4L8.12,15.88", "M14.47,14.48L20,20", "M8.12,8.12L12,12"],
    'flower': [circ(12, 12, 2.5), circ(12, 6, 2.5), circ(12, 18, 2.5), circ(6, 12, 2.5), circ(18, 12, 2.5)],
    'party': [rr(3, 4, 18, 18, 2), line(16, 2, 16, 6), line(8, 2, 8, 6), line(3, 10, 21, 10)],
    'tree': [poly((12, 2), (5, 12), (9, 12), (4, 19), (20, 19), (15, 12), (19, 12), close=True), line(12, 19, 12, 22)],
    'dumbbell': [line(7, 12, 17, 12), line(7, 7, 7, 17), line(17, 7, 17, 17), line(3, 9.5, 3, 14.5), line(21, 9.5, 21, 14.5)],
    'museum': [poly((3, 9), (12, 3), (21, 9), close=True), line(6, 9, 6, 19), line(10, 9, 10, 19), line(14, 9, 14, 19), line(18, 9, 18, 19), line(3, 21, 21, 21)],
    'bed': [line(2, 4, 2, 20), "M2,8h18a2,2 0 0,1 2,2v10", line(2, 17, 22, 17), line(6, 8, 6, 17)],
    'plane': ["M21,16v-2l-8,-5V3.5a1.5,1.5 0 0,0 -3,0V9l-8,5v2l8,-2.5V19l-2,1.5V22l3.5,-1 3.5,1v-1.5L13,19v-5.5z"],
    'ticket': ["M2,9a3,3 0 0,1 0,6v2a2,2 0 0,0 2,2h16a2,2 0 0,0 2,-2v-2a3,3 0 0,1 0,-6V7a2,2 0 0,0 -2,-2H4a2,2 0 0,0 -2,2z", line(13, 5, 13, 7), line(13, 17, 13, 19), line(13, 11, 13, 13)],
    'landmark': [line(3, 21, 21, 21), line(3, 10, 21, 10), poly((5, 6), (12, 3), (19, 6)), line(4, 10, 4, 21), line(20, 10, 20, 21), line(8, 14, 8, 17), line(12, 14, 12, 17), line(16, 14, 16, 17)],
    'mail': ["M4,4h16c1.1,0 2,.9 2,2v12c0,1.1 -.9,2 -2,2H4c-1.1,0 -2,-.9 -2,-2V6c0,-1.1 .9,-2 2,-2z", poly((22, 6), (12, 13), (2, 6))],
    'factory': ["M2,20V9l6,4V9l6,4V5h4v15z", line(2, 20, 22, 20), line(6, 17, 8, 17), line(11, 17, 13, 17), line(16, 17, 18, 17)],
    'package': [poly((16.5, 9.4), (7.5, 4.21)), "M21,16V8a2,2 0 0,0 -1,-1.73l-7,-4a2,2 0 0,0 -2,0l-7,4A2,2 0 0,0 3,8v8a2,2 0 0,0 1,1.73l7,4a2,2 0 0,0 2,0l7,-4A2,2 0 0,0 21,16z",
                poly((3.27, 6.96), (12, 12.01), (20.73, 6.96)), line(12, 22.08, 12, 12)],
    'truck': [poly((1, 3), (16, 3), (16, 16), (1, 16), close=True), poly((16, 8), (20, 8), (23, 11), (23, 16), (16, 16), close=True), circ(5.5, 18.5, 2.5), circ(18.5, 18.5, 2.5)],
}
# (icon key, fill the shape?)  -> extra filled variant used for "favourite on"
FILLED = {'heart_fill': 'heart', 'star_fill': 'star', 'pin_fill': 'pin'}

# ------------------------------------------------------------------------------------------------ validator
_TOK = re.compile(r'[MmLlHhVvCcSsQqTtAaZz]|[-+]?(?:\d*\.\d+|\d+\.?)(?:[eE][-+]?\d+)?')
_ARITY = {'M': 2, 'L': 2, 'T': 2, 'H': 1, 'V': 1, 'C': 6, 'S': 4, 'Q': 4, 'A': 7, 'Z': 0}


def validate(d, name):
    rest = _TOK.sub('', d.replace(',', ' ')).strip()
    assert not rest, f"{name}: illegal characters {rest!r} in {d}"
    toks = _TOK.findall(d)
    i, cmd = 0, None
    first = True
    while i < len(toks):
        t = toks[i]
        if t.isalpha():
            cmd = t.upper()
            i += 1
            if cmd == 'Z':
                continue
            if first:
                assert t in 'Mm', f"{name}: path must start with M: {d}"
            first = False
            n = _ARITY[cmd]
            args = toks[i:i + n]
            assert len(args) == n and all(not a.isalpha() for a in args), f"{name}: bad arity for {t} at {d[:60]}"
            i += n
            while i < len(toks) and not toks[i].isalpha():           # implicit repetition
                args = toks[i:i + n]
                assert len(args) == n and all(not a.isalpha() for a in args), f"{name}: bad repetition for {t}"
                if cmd == 'A':
                    assert args[3] in ('0', '1') and args[4] in ('0', '1'), f"{name}: arc flags must be 0/1: {args}"
                i += n
            if cmd == 'A':
                pass
        else:
            raise AssertionError(f"{name}: number without command near {t} in {d}")
    # arc flag check for the first arc of each command
    for m in re.finditer(r'[Aa]([^A-Za-z]*)', d):
        nums = _TOK.findall(m.group(1))
        for k in range(0, len(nums) - len(nums) % 7, 7):
            assert nums[k + 3] in ('0', '1') and nums[k + 4] in ('0', '1'), f"{name}: arc flags {nums[k:k+7]}"


def vector(paths, fill=False, size=24):
    body = []
    for p in paths:
        validate(p, 'icon')
    d = ' '.join(paths)
    fillc = '#FF000000' if fill else '#00000000'
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            f'<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="{size}dp" android:height="{size}dp" '
            f'android:viewportWidth="24" android:viewportHeight="24">\n'
            f'  <path android:pathData="{d}" android:strokeColor="#FF000000" android:strokeWidth="1.8" android:strokeLineCap="round" '
            f'android:strokeLineJoin="round" android:fillColor="{fillc}"/>\n</vector>\n')


def main():
    dr = os.path.join(OUT, 'drawable')
    os.makedirs(dr, exist_ok=True)
    n = 0
    for k, paths in ICONS.items():
        open(os.path.join(dr, f'ic_{k}.xml'), 'w', encoding='utf-8').write(vector(paths))
        n += 1
    for k, base in FILLED.items():
        open(os.path.join(dr, f'ic_{k}.xml'), 'w', encoding='utf-8').write(vector(ICONS[base], fill=True))
        n += 1
    # ---- launcher icon (adaptive foreground, 108dp canvas, content inside the 66dp safe zone)
    pin = "M54,24C42,24 33,33 33,45C33,60 54,82 54,82C54,82 75,60 75,45C75,33 66,24 54,24Z"
    validate(pin, 'launcher')
    open(os.path.join(dr, 'ic_launcher_fg.xml'), 'w', encoding='utf-8').write(
        '<?xml version="1.0" encoding="utf-8"?>\n<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp" '
        'android:viewportWidth="108" android:viewportHeight="108">\n'
        f'  <path android:pathData="{pin}" android:fillColor="#FFFFFFFF"/>\n'
        '  <path android:pathData="M54,36l3.2,6.9 7.5,.9 -5.5,5.2 1.4,7.4 -6.6,-3.7 -6.6,3.7 1.4,-7.4 -5.5,-5.2 7.5,-.9z" android:fillColor="#FFC8923B"/>\n</vector>\n')
    n += 1
    # ---- colours + themes
    os.makedirs(os.path.join(OUT, 'values'), exist_ok=True)
    open(os.path.join(OUT, 'values', 'colors.xml'), 'w', encoding='utf-8').write(
        '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n  <color name="ic_launcher_bg">#0B5D6B</color>\n  <color name="window_bg">#F6F4EF</color>\n'
        '  <color name="window_bg_night">#0E1416</color>\n</resources>\n')
    open(os.path.join(OUT, 'values', 'strings.xml'), 'w', encoding='utf-8').write(
        '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n  <string name="app_name">נקודות עניין</string>\n</resources>\n')
    open(os.path.join(OUT, 'values', 'themes.xml'), 'w', encoding='utf-8').write(
        '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n  <style name="AppTheme" parent="android:Theme.Material.Light.NoActionBar">\n'
        '    <item name="android:windowBackground">@color/window_bg</item>\n    <item name="android:statusBarColor">@color/window_bg</item>\n'
        '    <item name="android:navigationBarColor">@color/window_bg</item>\n    <item name="android:windowLightStatusBar">true</item>\n'
        '    <item name="android:textColorHighlight">#330B5D6B</item>\n  </style>\n</resources>\n')
    os.makedirs(os.path.join(OUT, 'values-night'), exist_ok=True)
    open(os.path.join(OUT, 'values-night', 'themes.xml'), 'w', encoding='utf-8').write(
        '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n  <style name="AppTheme" parent="android:Theme.Material.NoActionBar">\n'
        '    <item name="android:windowBackground">@color/window_bg_night</item>\n    <item name="android:statusBarColor">@color/window_bg_night</item>\n'
        '    <item name="android:navigationBarColor">@color/window_bg_night</item>\n    <item name="android:windowLightStatusBar">false</item>\n'
        '  </style>\n</resources>\n')
    os.makedirs(os.path.join(OUT, 'mipmap-anydpi-v26'), exist_ok=True)
    open(os.path.join(OUT, 'mipmap-anydpi-v26', 'ic_launcher.xml'), 'w', encoding='utf-8').write(
        '<?xml version="1.0" encoding="utf-8"?>\n<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
        '  <background android:drawable="@color/ic_launcher_bg"/>\n  <foreground android:drawable="@drawable/ic_launcher_fg"/>\n</adaptive-icon>\n')
    # ---- legacy PNG launcher icons (API < 26) + 512px store icon
    from PIL import Image, ImageDraw
    def render(px):
        S = 4
        W = px * S
        im = Image.new('RGBA', (W, W), (0, 0, 0, 0))
        d = ImageDraw.Draw(im)
        d.rounded_rectangle((0, 0, W - 1, W - 1), radius=int(W * 0.22), fill=(11, 93, 107, 255))
        k = W / 108.0
        # same pin geometry as the vector (cubic approximated with a polygon sampled from the bezier)
        def bez(p0, p1, p2, p3, n=24):
            return [((1 - t) ** 3 * p0[0] + 3 * (1 - t) ** 2 * t * p1[0] + 3 * (1 - t) * t ** 2 * p2[0] + t ** 3 * p3[0],
                     (1 - t) ** 3 * p0[1] + 3 * (1 - t) ** 2 * t * p1[1] + 3 * (1 - t) * t ** 2 * p2[1] + t ** 3 * p3[1]) for t in [i / n for i in range(n + 1)]]
        pts = bez((54, 24), (42, 24), (33, 33), (33, 45)) + bez((33, 45), (33, 60), (54, 82), (54, 82)) + bez((54, 82), (54, 82), (75, 60), (75, 45)) + bez((75, 45), (75, 33), (66, 24), (54, 24))
        d.polygon([(x * k, y * k) for x, y in pts], fill=(255, 255, 255, 255))
        star = [(54, 36), (57.2, 42.9), (64.7, 43.8), (59.2, 49), (60.6, 56.4), (54, 52.7), (47.4, 56.4), (48.8, 49), (43.3, 43.8), (50.8, 42.9)]
        d.polygon([(x * k, y * k) for x, y in star], fill=(200, 146, 59, 255))
        return im.resize((px, px), Image.LANCZOS)
    for dens, px in (('mdpi', 48), ('hdpi', 72), ('xhdpi', 96), ('xxhdpi', 144), ('xxxhdpi', 192)):
        os.makedirs(os.path.join(OUT, f'mipmap-{dens}'), exist_ok=True)
        render(px).save(os.path.join(OUT, f'mipmap-{dens}', 'ic_launcher.png'))
    os.makedirs(os.path.join(OUT, '..', '..', 'build'), exist_ok=True)
    render(512).save(os.path.join(OUT, '..', '..', 'build', 'store_icon_512.png'))
    print(f"generated {n} vector drawables, launcher icons, colours and themes")


if __name__ == '__main__':
    main()
