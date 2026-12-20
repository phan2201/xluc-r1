package androidx.test.platform.app;

import android.app.Instrumentation;
import android.os.Bundle;

/** Bản thay thế tối giản cho androidx.test:monitor (chỉ có trên kho Google, không tải được ở máy build). */
public final class InstrumentationRegistry {
    private static Instrumentation inst;
    private static Bundle args = new Bundle();
    public static void registerInstance(Instrumentation i, Bundle a) { inst = i; args = a; }
    public static Instrumentation getInstrumentation() { return inst; }
    public static Bundle getArguments() { return args; }
}
