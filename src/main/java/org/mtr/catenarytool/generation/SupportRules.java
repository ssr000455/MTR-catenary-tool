package org.mtr.catenarytool.generation;

import java.util.List;

/**
 * 支撑形式规则：根据样式、强制形式、环境与站台避让决定最终支撑形式与是否生成立柱。
 */
public final class SupportRules {

    public static final List<String> FORMS = List.of("single_arm", "double_arm", "gantry");

    private SupportRules() {
    }

    public static boolean isValidForm(String form) {
        return form != null && FORMS.contains(form);
    }

    public static String styleKind(String styleId) {
        if ("double_track_double_arm".equals(styleId)) {
            return "double_arm";
        }
        if ("gantry".equals(styleId)) {
            return "gantry";
        }
        return "single_arm";
    }

    /**
     * 优先级：强制形式 > 站台避让（门型跨线）> 隧道（单臂）> 桥梁（门型）> 样式默认。
     */
    public static String resolveKind(String styleKind, String forcedForm, SupportEnvironment environment,
                                     boolean platformNear) {
        if (isValidForm(forcedForm)) {
            return forcedForm;
        }
        if (platformNear) {
            return "gantry";
        }
        if (environment == SupportEnvironment.TUNNEL) {
            return "single_arm";
        }
        if (environment == SupportEnvironment.BRIDGE) {
            return "gantry";
        }
        return styleKind == null || styleKind.isEmpty() ? "single_arm" : styleKind;
    }

    public static boolean poleRequired(SupportEnvironment environment) {
        return environment != SupportEnvironment.TUNNEL;
    }

    public static String cycleForm(String current) {
        if (!isValidForm(current)) {
            return FORMS.get(0);
        }
        int index = FORMS.indexOf(current);
        return index + 1 >= FORMS.size() ? "" : FORMS.get(index + 1);
    }
}
