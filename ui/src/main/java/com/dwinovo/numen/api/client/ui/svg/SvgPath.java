package com.dwinovo.numen.api.client.ui.svg;

import java.awt.geom.Path2D;

/**
 * SVG 路径数据({@code d} 属性)读成 {@link Path2D}。只收图标文件用得到的全套命令:
 * M L H V C S Q T A Z 与它们的小写(相对)写法;数字可以紧贴着写({@code 1.2.3}、{@code -.5}、弧的标志位 {@code 011})。
 * 读不懂的直接抛 {@link IllegalArgumentException},不猜。
 */
public final class SvgPath {

    private final String d;
    private int pos;

    private SvgPath(String d) {
        this.d = d;
    }

    public static Path2D.Float parse(String d) {
        return new SvgPath(d).read();
    }

    private Path2D.Float read() {
        Path2D.Float path = new Path2D.Float();
        double cx = 0, cy = 0, startX = 0, startY = 0;
        // 上一段曲线的控制点:S/T 要它的镜像
        double lastCtrlX = 0, lastCtrlY = 0;
        char prev = 0;
        char cmd = 0;
        while (true) {
            skipSeparators();
            if (pos >= d.length()) break;
            char c = d.charAt(pos);
            if (Character.isLetter(c)) {
                cmd = c;
                pos++;
                if (cmd == 'Z' || cmd == 'z') {
                    path.closePath();
                    cx = startX;
                    cy = startY;
                    prev = cmd;
                    continue;
                }
            } else if (cmd == 0 || cmd == 'Z' || cmd == 'z') {
                throw error("numbers without a command");
            } else if (cmd == 'M') {
                cmd = 'L';   // M 后面多出来的坐标对是隐含的 L
            } else if (cmd == 'm') {
                cmd = 'l';
            }
            boolean rel = Character.isLowerCase(cmd);
            double ox = rel ? cx : 0, oy = rel ? cy : 0;
            switch (Character.toUpperCase(cmd)) {
                case 'M' -> {
                    cx = ox + num();
                    cy = oy + num();
                    startX = cx;
                    startY = cy;
                    path.moveTo(cx, cy);
                }
                case 'L' -> {
                    cx = ox + num();
                    cy = oy + num();
                    path.lineTo(cx, cy);
                }
                case 'H' -> {
                    cx = ox + num();
                    path.lineTo(cx, cy);
                }
                case 'V' -> {
                    cy = oy + num();
                    path.lineTo(cx, cy);
                }
                case 'C' -> {
                    double x1 = ox + num(), y1 = oy + num(), x2 = ox + num(), y2 = oy + num();
                    cx = ox + num();
                    cy = oy + num();
                    path.curveTo(x1, y1, x2, y2, cx, cy);
                    lastCtrlX = x2;
                    lastCtrlY = y2;
                }
                case 'S' -> {
                    boolean after = "CcSs".indexOf(prev) >= 0;
                    double x1 = after ? 2 * cx - lastCtrlX : cx, y1 = after ? 2 * cy - lastCtrlY : cy;
                    double x2 = ox + num(), y2 = oy + num();
                    cx = ox + num();
                    cy = oy + num();
                    path.curveTo(x1, y1, x2, y2, cx, cy);
                    lastCtrlX = x2;
                    lastCtrlY = y2;
                }
                case 'Q' -> {
                    double x1 = ox + num(), y1 = oy + num();
                    cx = ox + num();
                    cy = oy + num();
                    path.quadTo(x1, y1, cx, cy);
                    lastCtrlX = x1;
                    lastCtrlY = y1;
                }
                case 'T' -> {
                    boolean after = "QqTt".indexOf(prev) >= 0;
                    double x1 = after ? 2 * cx - lastCtrlX : cx, y1 = after ? 2 * cy - lastCtrlY : cy;
                    cx = ox + num();
                    cy = oy + num();
                    path.quadTo(x1, y1, cx, cy);
                    lastCtrlX = x1;
                    lastCtrlY = y1;
                }
                case 'A' -> {
                    double rx = num(), ry = num(), rot = num();
                    boolean large = flag(), sweep = flag();
                    double x = ox + num(), y = oy + num();
                    arc(path, cx, cy, rx, ry, rot, large, sweep, x, y);
                    cx = x;
                    cy = y;
                }
                default -> throw error("unknown command " + cmd);
            }
            prev = cmd;
        }
        return path;
    }

    /** SVG 规范附录 F.6 的端点式弧转中心式,再切成每段不超过 90° 的三次曲线。 */
    private static void arc(Path2D.Float path, double x0, double y0, double rx, double ry, double rotDeg,
                            boolean large, boolean sweep, double x, double y) {
        rx = Math.abs(rx);
        ry = Math.abs(ry);
        if (x0 == x && y0 == y) return;
        if (rx == 0 || ry == 0) {
            path.lineTo(x, y);
            return;
        }
        double phi = Math.toRadians(rotDeg), cosPhi = Math.cos(phi), sinPhi = Math.sin(phi);
        double dx = (x0 - x) / 2, dy = (y0 - y) / 2;
        double x1 = cosPhi * dx + sinPhi * dy, y1 = -sinPhi * dx + cosPhi * dy;
        double lambda = x1 * x1 / (rx * rx) + y1 * y1 / (ry * ry);
        if (lambda > 1) {
            double s = Math.sqrt(lambda);
            rx *= s;
            ry *= s;
        }
        double num = rx * rx * ry * ry - rx * rx * y1 * y1 - ry * ry * x1 * x1;
        double den = rx * rx * y1 * y1 + ry * ry * x1 * x1;
        double coef = Math.sqrt(Math.max(0, num / den)) * (large == sweep ? -1 : 1);
        double cxp = coef * rx * y1 / ry, cyp = -coef * ry * x1 / rx;
        double cx = cosPhi * cxp - sinPhi * cyp + (x0 + x) / 2;
        double cy = sinPhi * cxp + cosPhi * cyp + (y0 + y) / 2;
        double theta = angle(1, 0, (x1 - cxp) / rx, (y1 - cyp) / ry);
        double delta = angle((x1 - cxp) / rx, (y1 - cyp) / ry, (-x1 - cxp) / rx, (-y1 - cyp) / ry);
        if (!sweep && delta > 0) delta -= 2 * Math.PI;
        if (sweep && delta < 0) delta += 2 * Math.PI;
        int segments = (int) Math.ceil(Math.abs(delta) / (Math.PI / 2) - 1e-9);
        double step = delta / segments;
        double t = 4.0 / 3.0 * Math.tan(step / 4);
        double a = theta;
        for (int i = 0; i < segments; i++) {
            double cosA = Math.cos(a), sinA = Math.sin(a), cosB = Math.cos(a + step), sinB = Math.sin(a + step);
            // 单位圆上这一段的两个控制点,再拉伸、旋转、平移回去
            double[] c1 = place(cosA - t * sinA, sinA + t * cosA, rx, ry, cosPhi, sinPhi, cx, cy);
            double[] c2 = place(cosB + t * sinB, sinB - t * cosB, rx, ry, cosPhi, sinPhi, cx, cy);
            double[] e = i == segments - 1 ? new double[]{x, y} : place(cosB, sinB, rx, ry, cosPhi, sinPhi, cx, cy);
            path.curveTo(c1[0], c1[1], c2[0], c2[1], e[0], e[1]);
            a += step;
        }
    }

    private static double[] place(double ux, double uy, double rx, double ry, double cosPhi, double sinPhi,
                                  double cx, double cy) {
        double px = ux * rx, py = uy * ry;
        return new double[]{cosPhi * px - sinPhi * py + cx, sinPhi * px + cosPhi * py + cy};
    }

    private static double angle(double ux, double uy, double vx, double vy) {
        return Math.atan2(ux * vy - uy * vx, ux * vx + uy * vy);
    }

    // ---- 词法 ----

    private void skipSeparators() {
        while (pos < d.length() && (Character.isWhitespace(d.charAt(pos)) || d.charAt(pos) == ',')) pos++;
    }

    private double num() {
        skipSeparators();
        int start = pos;
        if (pos < d.length() && (d.charAt(pos) == '-' || d.charAt(pos) == '+')) pos++;
        boolean dot = false, digits = false;
        while (pos < d.length()) {
            char c = d.charAt(pos);
            if (c >= '0' && c <= '9') {
                digits = true;
                pos++;
            } else if (c == '.' && !dot) {
                dot = true;
                pos++;
            } else {
                break;
            }
        }
        if (!digits) throw error("a number was expected");
        if (pos < d.length() && (d.charAt(pos) == 'e' || d.charAt(pos) == 'E')) {
            int save = pos;
            pos++;
            if (pos < d.length() && (d.charAt(pos) == '-' || d.charAt(pos) == '+')) pos++;
            int expStart = pos;
            while (pos < d.length() && Character.isDigit(d.charAt(pos))) pos++;
            if (pos == expStart) pos = save;
        }
        return Double.parseDouble(d.substring(start, pos));
    }

    /** 弧的两个标志位各只有一个字符 0 或 1,后面可以不带分隔紧跟下一个数。 */
    private boolean flag() {
        skipSeparators();
        if (pos >= d.length()) throw error("an arc flag was expected");
        char c = d.charAt(pos++);
        if (c != '0' && c != '1') throw error("an arc flag must be 0 or 1");
        return c == '1';
    }

    private IllegalArgumentException error(String what) {
        return new IllegalArgumentException("SVG path: " + what + " at " + pos + " in \"" + d + "\"");
    }
}
