package com.dwinovo.numen.api.db;

import java.util.List;

/**
 * 一个部件的库结构:部件名加按顺序排的迁移步骤。步骤的编号就是它在表里的位置(第一步是 1),版本表记的是"跑到了第几步",
 * 所以已经发出去的步骤不许改、不许换位置,只能在末尾加。
 *
 * @param component 部件名;各部件互不重名,版本表按它记
 * @param steps     按顺序执行的迁移步骤
 */
public record Schema(String component, List<Step> steps) {

    public Schema {
        if (component == null || component.isBlank()) {
            throw new IllegalArgumentException("Schema needs a component name");
        }
        steps = List.copyOf(steps);
    }
}
