package com.dwinovo.numen.api.client.ui.svg;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.BasicStroke;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.io.InputStream;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 一枚 SVG 图标:图标与厂商标志的唯一来源是 SVG 文件,这里把文件读成"形状 + 画法"的清单,栅格化见 {@link SvgRaster}。
 *
 * <p>只认图标文件用得到的那一小撮:根 {@code svg} 的 {@code viewBox}(必须从 0 0 起),元素
 * {@code path / circle / rect / polygon / polyline / g} 与被 {@code clip-path} 引用的 {@code clipPath}
 * ({@code title / desc / defs} 本身不画),属性 {@code fill / stroke / stroke-width / stroke-linecap /
 * stroke-linejoin / fill-rule / opacity / fill-opacity / clip-path / transform}({@code translate / scale / matrix})。
 * 属性逐层继承,{@code none} 以外的 fill 与 stroke 都画成白色——颜色是画的时候着的,文件里的 {@code currentColor}
 * 就是"用调用方给的色"。读不懂的元素或写法抛 {@link IllegalArgumentException},不跳过。
 */
public final class SvgIcon {

    /**
     * 一块要画的东西:{@code shape} 已按 viewBox 坐标摆好(元素自己的 transform 也折进去了);
     * {@code strokeWidth} 大于 0 才描边,已按 transform 的缩放折算;{@code alpha} 是 opacity 与 fill-opacity 连乘的不透明度;
     * {@code clip} 非空时只画它里面的部分(clip-path)。
     */
    public record Piece(Shape shape, boolean fill, float strokeWidth, int cap, int join, float alpha, Shape clip) {}

    private final float width;
    private final float height;
    private final List<Piece> pieces;

    private SvgIcon(float width, float height, List<Piece> pieces) {
        this.width = width;
        this.height = height;
        this.pieces = List.copyOf(pieces);
    }

    public float viewWidth() {
        return width;
    }

    public float viewHeight() {
        return height;
    }

    public List<Piece> pieces() {
        return pieces;
    }

    public static SvgIcon parse(String xml) {
        return read(new InputSource(new StringReader(xml)));
    }

    public static SvgIcon parse(InputStream in) {
        return read(new InputSource(in));
    }

    private static final Style BASE = new Style("black", "none", 1f, Path2D.WIND_NON_ZERO, BasicStroke.CAP_BUTT,
            BasicStroke.JOIN_MITER, 1f);

    private static SvgIcon read(InputSource source) {
        Document doc;
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            doc = f.newDocumentBuilder().parse(source);
        } catch (java.io.IOException | org.xml.sax.SAXException | javax.xml.parsers.ParserConfigurationException e) {
            throw new IllegalArgumentException("SVG cannot be read: " + e.getMessage(), e);
        }
        Element root = doc.getDocumentElement();
        if (!"svg".equals(root.getTagName())) throw new IllegalArgumentException("not an svg: " + root.getTagName());
        String[] vb = root.getAttribute("viewBox").trim().split("[\\s,]+");
        if (vb.length != 4 || !vb[0].equals("0") || !vb[1].equals("0")) {
            throw new IllegalArgumentException("viewBox must be \"0 0 w h\": " + root.getAttribute("viewBox"));
        }
        Map<String, Element> clipPaths = new HashMap<>();
        index(root, clipPaths);
        List<Piece> out = new ArrayList<>();
        collect(root, BASE.over(root), new AffineTransform(), null, clipPaths, out);
        return new SvgIcon(Float.parseFloat(vb[2]), Float.parseFloat(vb[3]), out);
    }

    private static void index(Element parent, Map<String, Element> clipPaths) {
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (!(children.item(i) instanceof Element e)) continue;
            if ("clipPath".equals(e.getTagName()) && e.hasAttribute("id")) clipPaths.put(e.getAttribute("id"), e);
            index(e, clipPaths);
        }
    }

    /** 逐层继承的画法。 */
    private record Style(String fill, String stroke, float strokeWidth, int rule, int cap, int join, float fillOpacity) {

        Style over(Element e) {
            String fill = attr(e, "fill", this.fill);
            String stroke = attr(e, "stroke", this.stroke);
            float width = e.hasAttribute("stroke-width") ? Float.parseFloat(e.getAttribute("stroke-width")) : strokeWidth;
            int rule = e.hasAttribute("fill-rule")
                    ? ("evenodd".equals(e.getAttribute("fill-rule")) ? Path2D.WIND_EVEN_ODD : Path2D.WIND_NON_ZERO)
                    : this.rule;
            int cap = e.hasAttribute("stroke-linecap") ? cap(e.getAttribute("stroke-linecap")) : this.cap;
            int join = e.hasAttribute("stroke-linejoin") ? join(e.getAttribute("stroke-linejoin")) : this.join;
            float fo = e.hasAttribute("fill-opacity") ? Float.parseFloat(e.getAttribute("fill-opacity")) : fillOpacity;
            float group = e.hasAttribute("opacity") ? Float.parseFloat(e.getAttribute("opacity")) : 1f;
            return new Style(fill, stroke, width, rule, cap, join, fo * group);
        }

        private static String attr(Element e, String name, String inherited) {
            return e.hasAttribute(name) ? e.getAttribute(name).trim() : inherited;
        }

        private static int cap(String v) {
            return switch (v) {
                case "round" -> BasicStroke.CAP_ROUND;
                case "square" -> BasicStroke.CAP_SQUARE;
                case "butt" -> BasicStroke.CAP_BUTT;
                default -> throw new IllegalArgumentException("stroke-linecap " + v);
            };
        }

        private static int join(String v) {
            return switch (v) {
                case "round" -> BasicStroke.JOIN_ROUND;
                case "bevel" -> BasicStroke.JOIN_BEVEL;
                case "miter" -> BasicStroke.JOIN_MITER;
                default -> throw new IllegalArgumentException("stroke-linejoin " + v);
            };
        }
    }

    private static void collect(Element parent, Style inherited, AffineTransform ctm, Area clip,
                                Map<String, Element> clipPaths, List<Piece> out) {
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node n = children.item(i);
            if (!(n instanceof Element e)) continue;
            String tag = e.getTagName();
            if (tag.equals("title") || tag.equals("desc") || tag.equals("defs") || tag.equals("clipPath")
                    || tag.startsWith("sodipodi:")) {
                continue;
            }
            Style style = inherited.over(e);
            AffineTransform at = new AffineTransform(ctm);
            if (e.hasAttribute("transform")) at.concatenate(transform(e.getAttribute("transform")));
            Area here = clip;
            if (e.hasAttribute("clip-path")) {
                Area c = clipOf(e.getAttribute("clip-path"), clipPaths, at);
                if (here == null) {
                    here = c;
                } else {
                    here = new Area(here);
                    here.intersect(c);
                }
            }
            switch (tag) {
                case "g" -> collect(e, style, at, here, clipPaths, out);
                case "path" -> add(out, SvgPath.parse(e.getAttribute("d")), style, at, here);
                case "circle" -> {
                    double r = num(e, "r"), cx = num(e, "cx"), cy = num(e, "cy");
                    add(out, new Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r), style, at, here);
                }
                case "rect" -> {
                    double rx = e.hasAttribute("rx") ? num(e, "rx") : (e.hasAttribute("ry") ? num(e, "ry") : 0);
                    double ry = e.hasAttribute("ry") ? num(e, "ry") : rx;
                    add(out, new RoundRectangle2D.Double(num(e, "x"), num(e, "y"), num(e, "width"), num(e, "height"),
                            2 * rx, 2 * ry), style, at, here);
                }
                case "polygon" -> add(out, poly(e.getAttribute("points"), true), style, at, here);
                case "polyline" -> add(out, poly(e.getAttribute("points"), false), style, at, here);
                default -> throw new IllegalArgumentException("unsupported SVG element <" + tag + ">");
            }
        }
    }

    private static Area clipOf(String ref, Map<String, Element> clipPaths, AffineTransform at) {
        Matcher m = Pattern.compile("url\\(#([^)]+)\\)").matcher(ref);
        if (!m.matches()) throw new IllegalArgumentException("clip-path: " + ref);
        Element cp = clipPaths.get(m.group(1));
        if (cp == null) throw new IllegalArgumentException("clip-path refers to a missing clipPath: " + ref);
        List<Piece> shapes = new ArrayList<>();
        collect(cp, BASE.over(cp), at, null, clipPaths, shapes);
        Area union = new Area();
        for (Piece p : shapes) union.add(new Area(p.shape()));
        return union;
    }

    private static Path2D.Float poly(String points, boolean close) {
        String[] v = points.trim().split("[\\s,]+");
        if (v.length < 4 || v.length % 2 != 0) throw new IllegalArgumentException("points: " + points);
        Path2D.Float p = new Path2D.Float();
        p.moveTo(Float.parseFloat(v[0]), Float.parseFloat(v[1]));
        for (int i = 2; i < v.length; i += 2) p.lineTo(Float.parseFloat(v[i]), Float.parseFloat(v[i + 1]));
        if (close) p.closePath();
        return p;
    }

    private static void add(List<Piece> out, Shape shape, Style style, AffineTransform at, Area clip) {
        Path2D.Float path = new Path2D.Float(shape);
        path.setWindingRule(style.rule());
        Shape placed = at.createTransformedShape(path);
        // 变换后的路径显式再设一次填充规则,以文件里的 fill-rule 为准
        if (placed instanceof Path2D p) p.setWindingRule(style.rule());
        boolean fill = !"none".equals(style.fill());
        boolean stroke = !"none".equals(style.stroke()) && style.strokeWidth() > 0;
        // 线宽随等比缩放;图标文件里的 transform 只有等比缩放、平移与它们的矩阵写法
        float scale = (float) Math.sqrt(Math.abs(at.getDeterminant()));
        if (fill || stroke) {
            out.add(new Piece(placed, fill, stroke ? style.strokeWidth() * scale : 0f, style.cap(), style.join(),
                    style.fillOpacity(), clip));
        }
    }

    private static double num(Element e, String name) {
        return e.hasAttribute(name) ? Double.parseDouble(e.getAttribute(name)) : 0d;
    }

    /** {@code translate / scale / matrix},按书写顺序连乘。 */
    private static AffineTransform transform(String text) {
        AffineTransform t = new AffineTransform();
        Matcher m = Pattern.compile("(\\w+)\\(([^)]*)\\)").matcher(text);
        int end = 0;
        while (m.find()) {
            if (!text.substring(end, m.start()).isBlank()) throw new IllegalArgumentException("transform: " + text);
            end = m.end();
            String[] a = m.group(2).trim().split("[\\s,]+");
            switch (m.group(1)) {
                case "translate" -> t.translate(Double.parseDouble(a[0]), a.length > 1 ? Double.parseDouble(a[1]) : 0);
                case "scale" -> t.scale(Double.parseDouble(a[0]), a.length > 1 ? Double.parseDouble(a[1]) : Double.parseDouble(a[0]));
                case "matrix" -> {
                    if (a.length != 6) throw new IllegalArgumentException("transform: " + text);
                    t.concatenate(new AffineTransform(Double.parseDouble(a[0]), Double.parseDouble(a[1]),
                            Double.parseDouble(a[2]), Double.parseDouble(a[3]), Double.parseDouble(a[4]),
                            Double.parseDouble(a[5])));
                }
                default -> throw new IllegalArgumentException("unsupported transform " + m.group(1));
            }
        }
        if (!text.substring(end).isBlank()) throw new IllegalArgumentException("transform: " + text);
        return t;
    }
}
