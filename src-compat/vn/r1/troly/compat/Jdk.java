package vn.r1.troly.compat;

import java.io.UnsupportedEncodingException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.Charset;
import java.util.stream.IntStream;

/**
 * Các hàm Java đời mới mà Android 5.1 không có. Khi build, tools/compat/Compat.java sửa lời gọi trong
 * thư viện (NewPipe, Rhino...) trỏ về đây, nếu không app sẽ chết (NoSuchMethodError) khi gọi tới.
 * Biên dịch với android-34.jar; D8 chuyển IntStream sang bộ bổ sung Java.
 */
public final class Jdk {
    private Jdk() { }

    /** URLEncoder.encode(String, Charset) — Android 13 mới có. */
    public static String urlEncode(String s, Charset cs) {
        try { return URLEncoder.encode(s, cs.name()); }
        catch (UnsupportedEncodingException e) { throw new IllegalArgumentException(e); }
    }

    /** URLDecoder.decode(String, Charset) — Android 13 mới có. */
    public static String urlDecode(String s, Charset cs) {
        try { return URLDecoder.decode(s, cs.name()); }
        catch (UnsupportedEncodingException e) { throw new IllegalArgumentException(e); }
    }

    public static int[] codePointArray(CharSequence s) {
        int n = s.length(), k = 0;
        int[] tmp = new int[n];
        for (int i = 0; i < n; ) {
            int c = Character.codePointAt(s, i);
            tmp[k++] = c;
            i += Character.charCount(c);
        }
        int[] out = new int[k];
        System.arraycopy(tmp, 0, out, 0, k);
        return out;
    }

    /** CharSequence.codePoints() — Android 7 mới có. */
    public static IntStream codePoints(CharSequence s) { return IntStream.of(codePointArray(s)); }

    /** CharSequence.chars() — Android 7 mới có. */
    public static IntStream chars(CharSequence s) {
        int[] a = new int[s.length()];
        for (int i = 0; i < a.length; i++) a[i] = s.charAt(i);
        return IntStream.of(a);
    }

    /** Method.isDefault() — Android 7 mới có. */
    public static boolean isDefault(Method m) {
        return m.getDeclaringClass().isInterface()
                && (m.getModifiers() & (Modifier.ABSTRACT | Modifier.STATIC | Modifier.PUBLIC)) == Modifier.PUBLIC;
    }
}
