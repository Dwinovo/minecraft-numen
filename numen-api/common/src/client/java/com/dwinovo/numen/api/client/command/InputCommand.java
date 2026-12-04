package com.dwinovo.numen.api.client.command;

import com.dwinovo.numen.api.client.agent.RemoteCompanion;
import net.minecraft.client.resources.language.I18n;

/** 使用原有的 OwnerInput 通道;控制权限与输入路由均由服务端判定。 */
record InputCommand(String name, boolean takesText) implements ChatCommand {
    @Override public String description() { return I18n.get("numen.cmd.input." + name); }
    @Override public String argHint() { return takesText ? I18n.get("numen.cmd.input.message") : null; }
    @Override public boolean touchesContext() { return true; }
    @Override public String run(RemoteCompanion loop, String args) {
        if (takesText && args.isBlank()) return description();
        if (!takesText && !args.isBlank()) return description();
        loop.submitPrompt("/" + name + (takesText ? " " + args : ""));
        return null;
    }
}
