package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.task.Schedule;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/** 她的主人给她定的日程在座位上的样子({@link Schedule}):一条一个 JSON 对象,两端的编解码只在这一处。 */
final class HerSchedules {

    private HerSchedules() {}

    static JsonObject toJson(Schedule schedule) {
        JsonObject o = new JsonObject();
        o.addProperty("id", schedule.id());
        o.addProperty("words", schedule.words());
        o.addProperty("every", schedule.every());
        o.addProperty("due", schedule.due());
        return o;
    }

    static Schedule fromJson(JsonObject o) {
        return new Schedule(o.get("id").getAsString(), o.get("words").getAsString(), o.get("every").getAsLong(),
                o.get("due").getAsLong());
    }

    static JsonArray toJson(List<Schedule> schedules) {
        JsonArray array = new JsonArray();
        schedules.forEach(schedule -> array.add(toJson(schedule)));
        return array;
    }

    static List<Schedule> listFrom(JsonArray array) {
        List<Schedule> out = new ArrayList<>();
        array.forEach(e -> out.add(fromJson(e.getAsJsonObject())));
        return out;
    }
}
