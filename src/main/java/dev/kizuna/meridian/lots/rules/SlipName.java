package dev.kizuna.meridian.lots.rules;

/** 签上写的卷名。签竖着写，只放得下几个字，间隔号还会让整条字躺倒。 */
public final class SlipName {
    private static final String SEPARATOR = "·";

    private SlipName() { }

    /** 「袖手拳·上卷·外家」写「外家」；没有间隔号的原样写。 */
    public static String of(String volumeName) {
        return volumeName.substring(volumeName.lastIndexOf(SEPARATOR) + 1).strip();
    }
}
