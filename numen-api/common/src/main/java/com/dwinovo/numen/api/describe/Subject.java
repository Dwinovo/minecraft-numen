package com.dwinovo.numen.api.describe;

import com.dwinovo.numen.api.Question;
import com.dwinovo.numen.api.Questions;

/** "这是什么"问的是哪一种东西:一格方块、一只实体、一叠物品。每一种是一道题({@link Questions}),回答者声明的字段摊进它的结果里。 */
public enum Subject {
    BLOCK,
    ENTITY,
    ITEM;

    /** 这一种东西的那道题。 */
    public Question<? extends Describer<?>> question() {
        return switch (this) {
            case BLOCK -> Questions.BLOCK;
            case ENTITY -> Questions.ENTITY;
            case ITEM -> Questions.ITEM;
        };
    }
}
