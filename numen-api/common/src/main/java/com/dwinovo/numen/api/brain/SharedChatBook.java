package com.dwinovo.numen.api.brain;

import com.dwinovo.numen.api.store.JsonDoc;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 共享会话的持久记录与请求状态。身份由服务端传入,不存密钥、内部思考或主人私聊。 */
public final class SharedChatBook {
    public enum State { QUEUED, CHATTING, AWAITING_OWNER, APPROVED, EXECUTING, ANSWERED, DENIED, CANCELLED, FAILED }
    public record Row(String id, UUID guest, String name, String question, String reply, String action,
                      State state, long created, boolean publicChat, String detail) {
        public boolean terminal() {
            return state == State.ANSWERED || state == State.DENIED || state == State.CANCELLED || state == State.FAILED;
        }
        Row change(State next, String reply, String action, String detail) {
            return new Row(id, guest, name, question, reply, action, next, created, publicChat, detail);
        }
        public JsonObject json() {
            JsonObject o=new JsonObject();
            o.addProperty("id",id); o.addProperty("guest",guest.toString()); o.addProperty("name",name);
            o.addProperty("question",question); o.addProperty("reply",reply); o.addProperty("action",action);
            o.addProperty("state",state.name()); o.addProperty("created",created);
            o.addProperty("publicChat",publicChat); o.addProperty("detail",detail);
            return o;
        }
    }
    public static final int PAGE_SIZE=64, HISTORY_LIMIT=512;
    private final JsonDoc doc;
    private final List<Row> rows=new ArrayList<>();
    private int discarded;
    public SharedChatBook(JsonDoc doc) {
        this.doc=doc;
        JsonObject saved=doc.read().orElseGet(JsonObject::new);
        if (saved.has("discarded")) discarded=saved.get("discarded").getAsInt();
        if (saved.has("rows")) for (var item:saved.getAsJsonArray("rows")) {
            JsonObject o=item.getAsJsonObject();
            State state=State.valueOf(o.get("state").getAsString());
            String detail=o.get("detail").getAsString();
            if (state==State.CHATTING) state=State.QUEUED;
            // 已接受的世界动作不能在读盘时重放。由主人核对实际世界后另发请求。
            if (state==State.EXECUTING) { state=State.FAILED; detail="interrupted_restart"; }
            rows.add(new Row(o.get("id").getAsString(), UUID.fromString(o.get("guest").getAsString()),
                    o.get("name").getAsString(),o.get("question").getAsString(),o.get("reply").getAsString(),
                    o.get("action").getAsString(),state,o.get("created").getAsLong(),
                    o.get("publicChat").getAsBoolean(),detail));
        }
        save();
    }
    public Row get(String id) { return rows.stream().filter(r->r.id.equals(id)).findFirst().orElse(null); }
    public List<Row> rows() { return List.copyOf(rows); }
    public Row add(UUID guest,String name,String question,String nonce,boolean publicChat,long now) {
        UUID.fromString(nonce);
        if (question.isBlank() || question.length()>4096) throw new IllegalArgumentException("message_size");
        Row old=get(nonce);
        if (old!=null) {
            if (!old.guest.equals(guest) || !old.question.equals(question)) throw new IllegalArgumentException("duplicate_id");
            return old;
        }
        if (rows.stream().filter(r->!r.terminal()).count()>=64
                || rows.stream().filter(r->r.guest.equals(guest)&&!r.terminal()).count()>=8) {
            throw new IllegalArgumentException("queue_full");
        }
        Row row=new Row(nonce,guest,name,question,"","",State.QUEUED,now,publicChat,"");
        rows.add(row);
        while (rows.size()>HISTORY_LIMIT) {
            Row victim=rows.stream().filter(Row::terminal).findFirst().orElseThrow();
            rows.remove(victim); discarded++;
        }
        save(); return row;
    }
    public void change(String id,State state,String reply,String action,String detail) {
        for(int i=0;i<rows.size();i++) if(rows.get(i).id.equals(id)) {
            rows.set(i,rows.get(i).change(state,reply,action,detail)); save(); return;
        }
        throw new IllegalArgumentException("unknown_request");
    }
    public boolean decide(String id,boolean allow) {
        Row row=get(id);
        if(row==null || row.state!=State.AWAITING_OWNER) return false;
        change(id,allow?State.APPROVED:State.DENIED,row.reply,row.action,allow?"":"owner_denied"); return true;
    }
    public void cancelPending() {
        for(Row row:List.copyOf(rows)) if(!row.terminal()&&row.state!=State.EXECUTING)
            change(row.id,State.CANCELLED,row.reply,row.action,"sharing_disabled");
    }
    public JsonObject view(UUID viewer,boolean owner,String before) {
        return view(viewer, owner, before, java.util.Set.of());
    }
    /** Follow previously visible live cards through their terminal transition, even outside the history page. */
    public JsonObject view(UUID viewer,boolean owner,String before, java.util.Set<String> watched) {
        List<Row> visible=rows.stream().filter(r->owner||r.guest.equals(viewer)).toList();
        int end=visible.size();
        if(before!=null&&!before.isBlank()) for(int i=0;i<visible.size();i++) if(visible.get(i).id.equals(before)) { end=i; break; }
        int start=Math.max(0,end-PAGE_SIZE);
        JsonArray page=new JsonArray();
        List<Row> selected = new ArrayList<>(visible.subList(start,end));
        // 旧的待批/排队请求即使在最新历史页之外,也必须持续收到状态更新。
        if (before == null || before.isBlank()) for (Row row : visible)
            if ((!row.terminal() || watched.contains(row.id())) && !selected.contains(row)) selected.add(row);
        selected.sort(java.util.Comparator.comparingLong(Row::created));
        for(Row row:selected) {
            JsonObject o=row.json();
            int ahead=0;
            if(row.state==State.QUEUED||row.state==State.APPROVED) {
                for(Row candidate:rows) {
                    if(candidate.id.equals(row.id)) break;
                    if(candidate.state==row.state) ahead++;
                }
            }
            o.addProperty("ahead",ahead); page.add(o);
        }
        JsonObject result=new JsonObject(); result.addProperty("owner",owner); result.add("rows",page);
        result.addProperty("hasMore",start>0); result.addProperty("olderPage",before!=null&&!before.isBlank());
        result.addProperty("olderCursor",start<end ? visible.get(start).id() : "");
        JsonArray removed = new JsonArray();
        for (String id : watched) if (visible.stream().noneMatch(r -> r.id().equals(id))) removed.add(id);
        result.add("removed", removed);
        result.addProperty("discarded",discarded); return result;
    }
    private void save() {
        JsonObject o=new JsonObject(); JsonArray all=new JsonArray(); rows.forEach(r->all.add(r.json()));
        o.add("rows",all); o.addProperty("discarded",discarded); doc.write(o);
    }
}
