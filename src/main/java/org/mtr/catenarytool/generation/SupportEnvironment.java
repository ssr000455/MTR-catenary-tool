package org.mtr.catenarytool.generation;

/**
 * 支撑所在环境类型，用于自动切换适配的支撑形式。
 */
public enum SupportEnvironment {
    GROUND("ground"),
    BRIDGE("bridge"),
    TUNNEL("tunnel");

    private final String key;

    SupportEnvironment(String key) {
        this.key = key;
    }

    public String key() {
        return key;
    }

    public String translationKey() {
        return "environment.mtr_catenary_tool." + key;
    }

    public static SupportEnvironment fromKey(String key) {
        if (key != null) {
            for (SupportEnvironment environment : values()) {
                if (environment.key.equals(key)) {
                    return environment;
                }
            }
        }
        return GROUND;
    }
}
