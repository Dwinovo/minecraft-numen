package com.dwinovo.numen.api.scene;

import com.dwinovo.numen.api.sdk.EntityLabel;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 要一份场景时说的三项:看什么({@link Target},可以不说,不说就是她自己)、从哪看({@link View})、拍多大一块({@link #range})。
 * 视角的取值、范围的上下限与默认值只定义在这里,要用它们生成说明的地方直接读这些常量。
 *
 * <p>只有这一处把说话人写下的文字({@link #parse})读成值,读不成的说明哪一项不对。
 */
public record SceneRequest(Optional<Target> target, View view, int range) {

    /** 从哪看。 */
    public enum View {
        /** 目标身后斜上方。 */
        BEHIND,
        /** 目标正上方,垂直往下看,北朝上。 */
        ABOVE,
        /** 她眼睛的位置。 */
        EYES;

        /** 写出来的样子:小写的名字。 */
        public String wire() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** 看什么:一只实体的代号,或一格的坐标。 */
    public sealed interface Target {

        /** 写出来的样子:{@link #parse} 读回来是同一个目标。 */
        String wire();

        /** 一只实体,{@link EntityLabel} 的代号({@code cow@3f9a1c})。 */
        record Entity(String label) implements Target {
            @Override
            public String wire() {
                return label;
            }
        }

        /** 一格。 */
        record Cell(int x, int y, int z) implements Target {
            @Override
            public String wire() {
                return x + " " + y + " " + z;
            }
        }
    }

    public static final View DEFAULT_VIEW = View.BEHIND;
    /** 以中心为心的格数(水平与竖直都是),最小 {@value}。 */
    public static final int MIN_RANGE = 4;
    /** 以中心为心的格数,最大 {@value}:一边 65 格,五个区块宽。 */
    public static final int MAX_RANGE = 32;
    public static final int DEFAULT_RANGE = 12;

    /** 三个整数,每个至多九位(装得进 int),空白隔开。 */
    private static final Pattern CELL = Pattern.compile("(-?\\d{1,9})\\s+(-?\\d{1,9})\\s+(-?\\d{1,9})");

    public SceneRequest {
        if (range < MIN_RANGE || range > MAX_RANGE) {
            throw new IllegalArgumentException("range " + range + " is out of bounds: it must be from " + MIN_RANGE
                    + " to " + MAX_RANGE);
        }
    }

    /**
     * 把说话人写下的三项读成一份请求;每一项都可以没有({@code null} 或空白)。
     *
     * @throws IllegalArgumentException 哪一项读不成:写给她读的英文,说明要什么样子
     */
    public static SceneRequest parse(String target, String view, Integer range) {
        return new SceneRequest(parseTarget(target), parseView(view), range == null ? DEFAULT_RANGE : range);
    }

    private static View parseView(String text) {
        if (text == null || text.isBlank()) {
            return DEFAULT_VIEW;
        }
        for (View view : View.values()) {
            if (view.wire().equals(text.strip().toLowerCase(Locale.ROOT))) {
                return view;
            }
        }
        throw new IllegalArgumentException("unknown view '" + text + "': use "
                + Arrays.stream(View.values()).map(View::wire).collect(Collectors.joining(", ")));
    }

    private static Optional<Target> parseTarget(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        String stripped = text.strip();
        if (EntityLabel.valid(stripped)) {
            return Optional.of(new Target.Entity(stripped));
        }
        Matcher cell = CELL.matcher(stripped);
        if (cell.matches()) {
            return Optional.of(new Target.Cell(Integer.parseInt(cell.group(1)), Integer.parseInt(cell.group(2)),
                    Integer.parseInt(cell.group(3))));
        }
        throw new IllegalArgumentException("target '" + text + "' is neither an entity id (like cow@3f9a1c) nor "
                + "coordinates written \"x y z\" (like \"12 64 -30\")");
    }
}
