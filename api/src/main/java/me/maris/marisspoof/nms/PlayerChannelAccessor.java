package me.maris.marisspoof.nms;

import org.bukkit.entity.Player;

public interface PlayerChannelAccessor {
    Object findChannel(Player player) throws ReflectiveOperationException;
}
