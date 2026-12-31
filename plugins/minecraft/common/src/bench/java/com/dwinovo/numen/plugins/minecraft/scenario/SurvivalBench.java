package com.dwinovo.numen.plugins.minecraft.scenario;

import com.dwinovo.numen.api.gametest.GameTestSuite;
import com.dwinovo.numen.bench.Bench;
import com.dwinovo.numen.bench.Budget;
import com.dwinovo.numen.bench.Scenario;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.TestFunction;

import java.util.Collection;
import java.util.List;

/** 单独选 -Pbench=survival 才跑这组,日常回归仍只跑 vanilla。 */
public final class SurvivalBench implements GameTestSuite {

    /** 短任务用相同的调用和时间上限,避免一次没找到材料耗尽整批的时间。 */
    interface Order extends Scenario {
        @Override
        default Budget budget() {
            return new Budget(12, 1);
        }
    }

    @Override
    public List<Class<?>> classes() {
        return List.of(SurvivalBench.class);
    }

    @GameTestGenerator
    public static Collection<TestFunction> scenarios() {
        return Bench.suite("survival", "Survival orders: crafting, storage and work on site.", suite -> {
            CraftOrders.register(suite);
            StockOrders.register(suite);
            SiteOrders.register(suite);
        });
    }
}
