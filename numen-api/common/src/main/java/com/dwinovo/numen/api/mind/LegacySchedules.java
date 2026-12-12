package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.task.Schedule;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * 日程还在主人电脑上的时候的样子:她的家里 {@code schedules.json},{@code schedules} 一张表,每项 {@code id}、{@code text}、{@code every}(游戏刻)、
 * {@code next}(下次到点的主世界游戏刻)。现在日程在服务端,本类只为把那个旧文件交给服务端一次:读出来({@link #read}),
 * 服务端答复之后把文件改名({@link #handedOver}),旧文件不删。
 */
public final class LegacySchedules {

    /** 旧文件在她的家里叫什么。 */
    public static final String FILE = "schedules.json";
    /** 交给服务端之后旧文件改成这个名字:它不再叫 {@code schedules.json},以后删光了日程也不会被旧文件翻回来。 */
    private static final String HANDED_OVER = "schedules.handed-over.json";

    private LegacySchedules() {}

    /** 文件里的全部日程;没有这个文件是空表,读不通记一行并当没有(文件留着,下次坐上座位再试)。 */
    public static List<Schedule> read(Path file) {
        List<Schedule> out = new ArrayList<>();
        if (!Files.isRegularFile(file)) {
            return out;
        }
        try {
            JsonObject doc = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            if (doc.has("schedules")) {
                doc.getAsJsonArray("schedules").forEach(e -> {
                    JsonObject o = e.getAsJsonObject();
                    out.add(new Schedule(o.get("id").getAsString(), o.get("text").getAsString(), o.get("every").getAsLong(),
                            o.get("next").getAsLong()));
                });
            }
        } catch (IOException | RuntimeException e) {
            Constants.LOG.warn("[numen-schedule] cannot read the old schedules file {}: {}", file, e.toString());
            return List.of();
        }
        return out;
    }

    /** 服务端答复了:旧文件改名,不删。改不成记一行,下次坐上座位还会再问。 */
    public static void handedOver(Path file) {
        try {
            Files.move(file, file.resolveSibling(HANDED_OVER), StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Constants.LOG.warn("[numen-schedule] the server answered for the schedules in {}, but the file could not be renamed: {}",
                    file, e.toString());
        }
    }
}
