package com.dwinovo.numen.api.agent.catalog;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * 厂家标志:随包带的 models.dev 标志(单色矢量,{@code currentColor}),文件名是厂家 id,
 * 与 {@link BundledSnapshot} 同一次由 {@code :ai:updateModelsSnapshot} 手动更新、提交进仓库。
 * 没有标志的厂家就是没有——不画占位图。
 */
public final class ProviderLogos {

    /** 标志文件所在的资源目录。 */
    public static final String DIR = "numen_provider_logos";

    private ProviderLogos() {}

    /** 这家的标志(SVG 原文);models.dev 没有给这家画标志时是 {@code null}。 */
    public static String of(String provider) {
        try (InputStream in = ProviderLogos.class.getResourceAsStream("/" + DIR + "/" + provider + ".svg")) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static final Set<String> TAGS = Set.of("svg", "g", "path", "rect", "circle", "polygon", "polyline",
            "defs", "clipPath", "title", "desc");
    private static final Set<String> PAINTS = Set.of("currentColor", "none", "black");

    /**
     * 收不收这份标志:只收能照"单色标志"画出来的——全是简单矢量图形(没有文字、位图、图案、样式表),
     * 颜色只有 currentColor / 黑 / 无,{@code viewBox} 从 0 0 起。更新快照时用它挑,
     * 画不对的不进包(那一家就没有标志),不在运行时猜。
     */
    public static boolean monochromeMark(String svg) {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            DocumentBuilder builder = f.newDocumentBuilder();
            // 读不懂就是"不收",解析器不必往 stderr 吵
            builder.setErrorHandler(new org.xml.sax.helpers.DefaultHandler() {
                @Override
                public void fatalError(org.xml.sax.SAXParseException e) throws org.xml.sax.SAXException {
                    throw e;
                }
            });
            Document doc = builder.parse(new InputSource(new StringReader(svg)));
            Element root = doc.getDocumentElement();
            String[] vb = root.getAttribute("viewBox").trim().split("[\\s,]+");
            if (vb.length != 4 || !vb[0].equals("0") || !vb[1].equals("0")) return false;
            return plain(root);
        } catch (IOException | org.xml.sax.SAXException | javax.xml.parsers.ParserConfigurationException e) {
            return false;
        }
    }

    private static boolean plain(Element e) {
        if (!TAGS.contains(e.getTagName())) return false;
        NamedNodeMap attrs = e.getAttributes();
        for (int i = 0; i < attrs.getLength(); i++) {
            Node a = attrs.item(i);
            String name = a.getNodeName();
            String value = a.getNodeValue().trim();
            if (name.equals("fill") || name.equals("stroke")) {
                if (!PAINTS.contains(value)) return false;
            } else if (name.equals("style") || name.equals("stroke-dasharray")) {
                return false;
            } else if (name.equals("transform") && !value.matches("(?:(?:translate|scale|matrix)\\([^)]*\\)\\s*)+")) {
                return false;
            } else if (name.equals("clip-path") && !value.matches("url\\(#[^)]+\\)")) {
                return false;
            }
        }
        NodeList kids = e.getChildNodes();
        for (int i = 0; i < kids.getLength(); i++) {
            if (kids.item(i) instanceof Element k && !plain(k)) return false;
        }
        return true;
    }
}
