package me.maris.marisspoof.nms.v26_1_2;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import me.maris.marisspoof.nms.PlayerChannelAccessor;
import org.bukkit.entity.Player;

public final class V26_1_2PlayerChannelAccessor implements PlayerChannelAccessor {
    @Override
    public Object findChannel(Player player) throws ReflectiveOperationException {
        Object handle = invoke(player, "getHandle");
        Object serverGamePacketListener = readFieldDeep(handle, "connection");
        Object connection = readFieldDeep(serverGamePacketListener, "connection");
        return readFieldDeep(connection, "channel");
    }

    private Object invoke(Object target, String methodName) throws ReflectiveOperationException {
        Method method = target.getClass().getMethod(methodName);
        method.setAccessible(true);
        return method.invoke(target);
    }

    private Object readFieldDeep(Object target, String name) throws ReflectiveOperationException {
        Class<?> type = target.getClass();
        while (type != null) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException ignored) {
                type = type.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }
}
