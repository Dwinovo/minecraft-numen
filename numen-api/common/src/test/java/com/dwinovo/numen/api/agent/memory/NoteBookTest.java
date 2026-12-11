package com.dwinovo.numen.api.agent.memory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 札记本:她写什么就存什么,索引是算出来的。
 *
 * <p>这里守的是几件事——索引行等于 {@code description}、天数由我们盖、模型写的名字归成同一个键、写进去的东西在背景里交给服务端、
 * 正文要才取。
 */
class NoteBookTest {

    private int day = 12;

    private MemoryShelf shelf;
    private NoteBook notes;

    @BeforeEach
    void wire() {
        shelf = new MemoryShelf();
        notes = new NoteBook(shelf, () -> day);
    }

    @Test
    void aNoteSurvivesAndItsDescriptionIsTheIndexLine() {
        NoteBook book = notes;
        book.write("main-base", "主基地 -340,68,120,门朝东", "world",
                "门口两个箱子:左边放矿,右边放食物。");

        List<NoteBook.Header> index = notes.index();
        assertEquals(1, index.size());
        NoteBook.Header n = index.get(0);
        assertEquals("main-base", n.name());
        assertEquals("主基地 -340,68,120,门朝东", n.description());
        assertEquals("world", n.type());
        assertEquals(12, n.day());
        assertEquals(List.of("put main-base"), shelf.log, "it went to the server in the background");
        assertEquals("门口两个箱子:左边放矿,右边放食物。", shelf.held.get("main-base").content());
    }

    @Test
    void theDayIsStampedByUsNotByHer() {
        NoteBook book = notes;
        book.write("a", "第一条", "world", "");
        day = 40;
        book.write("b", "第二条", "lesson", "");

        // 新的排在前:索引的顺序要稳定,注入的字节才稳定
        List<NoteBook.Header> index = book.index();
        assertEquals(List.of("b", "a"), index.stream().map(NoteBook.Header::name).toList());
        assertEquals(40, index.get(0).day());
        assertEquals(12, index.get(1).day());
    }

    @Test
    void theIndexBlockCarriesTheBalanceButNotTheBodies() {
        NoteBook book = notes;
        book.write("swamp", "东边沼泽过不去,得绕北", "lesson", "试了三次,A* 每次都报无路。");

        String xml = book.formatXml();
        assertEquals("""
                <memory count="1/50">
                swamp | D12 lesson | 东边沼泽过不去,得绕北
                </memory>""", xml);
        assertFalse(xml.contains("试了三次"), "正文要她自己 recall,不白塞进上下文");
    }

    @Test
    void anEmptyBookInjectsNothing() {
        assertEquals("", notes.formatXml());
    }

    @Test
    void recallFetchesTheBodyFromTheServerOnlyForANoteInTheIndex() {
        NoteBook book = notes;
        book.write("swamp", "东边沼泽过不去", "lesson", "试了三次,A* 每次都报无路。");

        assertEquals("试了三次,A* 每次都报无路。", book.read("swamp").join().content());
        assertNull(book.read("never-wrote-this").join(), "没有的条目就是没有,不编一条出来");
    }

    /** 服务端给的索引一次换进来:之后的读写都以它为底。 */
    @Test
    void sittingAtTheSeatReplacesTheIndexWithTheServers() {
        notes.write("old", "旧的", "world", "");
        int before = notes.revision();

        notes.load(List.of(new NoteBook.Header("served", "服务端的", "lesson", 3)));

        assertEquals(List.of("served"), notes.index().stream().map(NoteBook.Header::name).toList());
        assertTrue(notes.revision() > before, "the injector re-pastes the index she has now");
    }

    @Test
    void adoptingAddsWhatIsNotThereAndLeavesWhatIs() {
        notes.write("base", "新写的", "world", "");

        notes.adopt(List.of(new NoteBook.Header("base", "旧的说法", "world", 1), new NoteBook.Header("old", "旧的", "world", 1)));

        assertEquals("新写的", notes.find("base").description());
        assertEquals(2, notes.index().size());
    }

    /** 名字不论怎么写,同一件事得到同一个键。 */
    @Test
    void aNameIsReducedToLettersDigitsAndHyphens() {
        NoteBook book = notes;
        book.write("../../Escaped Note", "想跑出去", "world", "");

        assertEquals("escaped-note", book.index().get(0).name());
        assertEquals("escaped-note", book.find("escaped note").name(), "found by any spelling of it");
    }

    @Test
    void aNameWithNoLettersIsRefused() {
        NoteBook book = notes;
        assertThrows(IllegalArgumentException.class, () -> book.write("///", "x", "world", ""));
    }

    @Test
    void aNoteWithoutADescriptionIsRefused() {
        NoteBook book = notes;
        assertThrows(IllegalArgumentException.class,
                () -> book.write("x", "  ", "world", "正文写了也没用"));
    }

    /** 索引行按定义是一行:她写成多行,换行会把索引弄乱。 */
    @Test
    void aMultiLineDescriptionIsFoldedBackOntoOneLine() {
        NoteBook book = notes;
        book.write("base", "主基地\n-340,68,120", "world", "");

        assertEquals("主基地 -340,68,120", book.index().get(0).description());
        assertEquals("主基地 -340,68,120", shelf.held.get("base").description(), "the server holds the folded line too");
    }

    @Test
    void writingTheSameNameReplacesIt() {
        NoteBook book = notes;
        book.write("base", "旧的说法", "world", "");
        book.write("base", "新的说法", "world", "");

        assertEquals(1, book.index().size());
        assertEquals("新的说法", book.index().get(0).description());
    }

    @Test
    void anUnnamedNoteTakesTheSmallestFreeNoteNumber() {
        NoteBook book = notes;

        assertEquals("note-1", book.write(null, "第一条", "world", "").name());
        assertEquals("note-2", book.write(null, "第二条", "world", "").name());
        book.forget("note-1");
        assertEquals("note-1", book.write(null, "补上第一个空位", "world", "").name());
    }

    @Test
    void aTypeIsOneOfTheThreeOrTheDefault() {
        assertEquals(NoteBook.DEFAULT_TYPE, NoteBook.typeOrDefault(null));
        assertEquals("lesson", NoteBook.typeOrDefault("lesson"));
        assertThrows(IllegalArgumentException.class, () -> NoteBook.typeOrDefault("reference"));
    }

    @Test
    void forgettingRemovesItHereAndOnTheServer() {
        NoteBook book = notes;
        book.write("base", "主基地", "world", "");

        assertTrue(book.forget("base"));
        assertTrue(book.index().isEmpty());
        assertEquals(List.of("put base", "forget base"), shelf.log);
        assertFalse(book.forget("base"), "已经没了就是没了");
        assertEquals(2, shelf.log.size(), "forgetting what is not there tells the server nothing");
    }

    @Test
    void clearingForgetsEverythingWithOneMessage() {
        notes.write("a", "一", "world", "");
        notes.write("b", "二", "world", "");

        notes.clear();

        assertTrue(notes.index().isEmpty());
        assertEquals(List.of("put a", "put b", "clear"), shelf.log);
        assertTrue(shelf.held.isEmpty());
    }

    @Test
    void everyWriteBumpsTheRevisionSoTheInjectorKnowsToResend() {
        NoteBook book = notes;
        int before = book.revision();
        book.write("a", "一", "world", "");
        book.forget("a");
        assertEquals(before + 2, book.revision());
    }

    /**
     * 工具那侧和注入那侧各自 {@code of(uuid)},拿到的必须是同一本——不然 remember 写完,
     * 注入那侧的 revision 纹丝不动,索引就再也不重贴了。
     */
    @Test
    void theToolSideAndTheInjectorSideShareOneBook() {
        NoteBook injector = notes;
        int before = injector.revision();

        notes.write("base", "主基地", "world", "");

        assertEquals(before + 1, injector.revision(), "写在另一处,这一侧也得看得见");
    }
}
