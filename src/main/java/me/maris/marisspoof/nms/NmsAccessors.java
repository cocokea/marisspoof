package me.maris.marisspoof.nms;

public final class NmsAccessors {
    private static final String[] ACCESSOR_CLASSES = {
            "me.maris.marisspoof.nms.v26_1_2.V26_1_2PlayerChannelAccessor",
            "me.maris.marisspoof.nms.v1_21.V1_21PlayerChannelAccessor",
            "me.maris.marisspoof.nms.v1_20.V1_20PlayerChannelAccessor"
    };

    private NmsAccessors() {
    }

    public static PlayerChannelAccessor createPlayerChannelAccessor() {
        for (String className : ACCESSOR_CLASSES) {
            try {
                Class<?> type = Class.forName(className);
                Object instance = type.getDeclaredConstructor().newInstance();
                if (instance instanceof PlayerChannelAccessor accessor) {
                    return accessor;
                }
            } catch (ReflectiveOperationException ignored) {
            }
        }
        return new ReflectionFallbackPlayerChannelAccessor();
    }
}
