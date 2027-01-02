package dev.local.wakeuplite;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** WakeUp 7.0.0 only: make the locally stored membership look active without any server call. */
public final class VipUnlock {
    public static final long END_SECONDS = 4102444800L; // 2100-01-01T00:00:00Z
    public static final String LOCAL_UID = "10001";
    private static final String USER = "com.suda.yzune.wakeupschedule.login.api.UserInfo";
    private static Object synthetic;
    private static ClassLoader syntheticLoader;

    private VipUnlock() {}

    /** Keep a real profile when one exists, otherwise return a reusable local VIP profile. */
    public static synchronized Object upgrade(ClassLoader loader, Object original) {
        try {
            if (original == null) {
                if (synthetic != null && syntheticLoader == loader) return synthetic;
                Class<?> type = Class.forName(USER, false, loader);
                Object created = type.getDeclaredConstructor().newInstance();
                fill(created, true);
                synthetic = created;
                syntheticLoader = loader;
                return created;
            }
            fill(original, false);
            return original;
        } catch (Throwable ignored) {
            return original;
        }
    }

    private static void fill(Object user, boolean fresh) throws ReflectiveOperationException {
        put(user, "vipStatus", 1);
        put(user, "vipEndTime", END_SECONDS);
        put(user, "isPermanentVip", 1);
        put(user, "vipType", 1);
        if (fresh) {
            put(user, "uid", LOCAL_UID);
            put(user, "phone", "VIP会员");
            put(user, "uname", "VIP会员");
            put(user, "nickName", "VIP会员");
        } else {
            if (blank(user, "uid")) put(user, "uid", LOCAL_UID);
            if (blank(user, "phone")) put(user, "phone", "VIP会员");
            if (blank(user, "uname")) put(user, "uname", "VIP会员");
        }
    }

    private static boolean blank(Object target, String name) {
        try {
            Object value = target.getClass().getField(name).get(target);
            return !(value instanceof String text) || text.isEmpty();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void put(Object target, String name, Object value) throws ReflectiveOperationException {
        Field field = target.getClass().getField(name);
        field.set(target, value);
    }

    /** After ProfileMainFragment's card updater runs, pin the card to the active VIP state. */
    public static void showCard(Object fragment, ClassLoader loader) {
        try {
            Class<?> owner = fragment.getClass();
            Method getter = owner.getDeclaredMethod("o00Oo0");
            getter.setAccessible(true);
            Object card = getter.invoke(fragment);
            if (card != null) {
                card.getClass().getMethod("setVisibility", int.class).invoke(card, 0);
            }
            Class<?> state = Class.forName(
                    "com.suda.yzune.wakeupschedule.profile.pages.main.oo000o", false, loader);
            Object active = state.getDeclaredConstructor(String.class, String.class,
                            String.class, String.class, boolean.class)
                    .newInstance("VIP会员", "", "尊享权益", "", true);
            Method setter = owner.getDeclaredMethod("o000OOo", state);
            setter.setAccessible(true);
            setter.invoke(fragment, active);
        } catch (Throwable ignored) {
        }
    }
}
