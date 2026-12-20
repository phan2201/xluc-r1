import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;

/**
 * Công cụ build (chạy trên máy tính, dùng thư viện ASM):
 *
 *   patch <thư-mục-ra> <jar...>      Sửa lời gọi các hàm Java mà Android 5.1 không có, trỏ về
 *                                    vn.r1.troly.compat.Jdk. Ghi jar đã sửa vào thư-mục-ra.
 *   callers <trace.txt> <jar...>     Từ kết quả R8 TraceReferences (các hàm thiếu trên Android 5.1),
 *                                    liệt kê MỌI chỗ gọi tới chúng: "lớp-gọi.hàm -> hàm-thiếu".
 */
public class Compat {
    static final String JDK = "vn/r1/troly/compat/Jdk";

    /** owner.name+desc -> {tên mới, desc mới} trong lớp Jdk (gọi tĩnh). */
    static final Map<String, String[]> MAP = new LinkedHashMap<>();
    static {
        MAP.put("java/net/URLEncoder.encode(Ljava/lang/String;Ljava/nio/charset/Charset;)Ljava/lang/String;",
                new String[]{"urlEncode", "(Ljava/lang/String;Ljava/nio/charset/Charset;)Ljava/lang/String;"});
        MAP.put("java/net/URLDecoder.decode(Ljava/lang/String;Ljava/nio/charset/Charset;)Ljava/lang/String;",
                new String[]{"urlDecode", "(Ljava/lang/String;Ljava/nio/charset/Charset;)Ljava/lang/String;"});
        for (String o : new String[]{"java/lang/String", "java/lang/CharSequence", "java/lang/StringBuilder", "java/lang/StringBuffer"}) {
            MAP.put(o + ".codePoints()Ljava/util/stream/IntStream;", new String[]{"codePoints", "(Ljava/lang/CharSequence;)Ljava/util/stream/IntStream;"});
            MAP.put(o + ".chars()Ljava/util/stream/IntStream;", new String[]{"chars", "(Ljava/lang/CharSequence;)Ljava/util/stream/IntStream;"});
        }
        MAP.put("java/lang/reflect/Method.isDefault()Z", new String[]{"isDefault", "(Ljava/lang/reflect/Method;)Z"});
    }

    public static void main(String[] a) throws Exception {
        if (a.length >= 2 && a[0].equals("patch")) patch(new File(a[1]), Arrays.copyOfRange(a, 2, a.length));
        else if (a.length >= 2 && a[0].equals("callers")) callers(new File(a[1]), Arrays.copyOfRange(a, 2, a.length));
        else { System.err.println("Dùng: patch <dir> <jar...> | callers <trace.txt> <jar...>"); System.exit(2); }
    }

    // ---------------------------------------------------------------- patch

    static final Map<String, Integer> counts = new TreeMap<>();

    static void patch(File outDir, String[] jars) throws IOException {
        outDir.mkdirs();
        for (String j : jars) {
            File in = new File(j), out = new File(outDir, in.getName());
            try (ZipFile zf = new ZipFile(in); ZipOutputStream zo = new ZipOutputStream(new FileOutputStream(out))) {
                Set<String> seen = new HashSet<>();
                for (Enumeration<? extends ZipEntry> en = zf.entries(); en.hasMoreElements(); ) {
                    ZipEntry e = en.nextElement();
                    if (!seen.add(e.getName())) continue;
                    byte[] data = readAll(zf.getInputStream(e));
                    if (e.getName().endsWith(".class") && !e.getName().startsWith("META-INF/")) data = patchClass(data);
                    ZipEntry ne = new ZipEntry(e.getName());
                    ne.setTime(e.getTime());
                    zo.putNextEntry(ne);
                    zo.write(data);
                    zo.closeEntry();
                }
            }
        }
        int total = 0;
        for (Map.Entry<String, Integer> c : counts.entrySet()) { System.out.println("  sửa " + c.getValue() + " chỗ gọi " + c.getKey()); total += c.getValue(); }
        System.out.println("Đã sửa " + total + " chỗ gọi hàm Android 5.1 không có");
    }

    static byte[] patchClass(byte[] data) {
        ClassReader cr = new ClassReader(data);
        ClassWriter cw = new ClassWriter(cr, 0);
        final boolean[] changed = {false};
        cr.accept(new ClassVisitor(Opcodes.ASM9, cw) {
            @Override public MethodVisitor visitMethod(int acc, String name, String desc, String sig, String[] ex) {
                return new MethodVisitor(Opcodes.ASM9, super.visitMethod(acc, name, desc, sig, ex)) {
                    @Override public void visitMethodInsn(int op, String owner, String n, String d, boolean itf) {
                        String key = owner + "." + n + d;
                        String[] r = MAP.get(key);
                        boolean ok = r != null && (op == Opcodes.INVOKESTATIC) == (d.equals(r[1]));
                        if (ok) {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, JDK, r[0], r[1], false);
                            counts.merge(owner.replace('/', '.') + "." + n, 1, Integer::sum);
                            changed[0] = true;
                        } else super.visitMethodInsn(op, owner, n, d, itf);
                    }
                };
            }
        }, 0);
        return changed[0] ? cw.toByteArray() : data;
    }

    // ---------------------------------------------------------------- callers

    static void callers(File trace, String[] jars) throws IOException {
        Set<String> classes = new HashSet<>(), members = new HashSet<>();
        for (String line : Files.readAllLines(trace.toPath())) {
            line = line.replaceFirst("^Error: ", "");
            int r = line.indexOf(" (referenced from:");
            if (r < 0) continue;
            String s = line.substring(0, r);
            if (s.startsWith("Missing class ")) classes.add(s.substring(14).trim());
            else if (s.startsWith("Missing method ") || s.startsWith("Missing field ")) members.add(s.substring(s.indexOf(' ', 8) + 1).trim());
        }
        TreeSet<String> out = new TreeSet<>();
        for (String j : jars) {
            try (ZipFile zf = new ZipFile(j)) {
                for (Enumeration<? extends ZipEntry> en = zf.entries(); en.hasMoreElements(); ) {
                    ZipEntry e = en.nextElement();
                    if (!e.getName().endsWith(".class") || e.getName().startsWith("META-INF/")) continue;
                    scan(readAll(zf.getInputStream(e)), classes, members, out);
                }
            }
        }
        for (String s : out) System.out.println(s);
    }

    static String pretty(Type t) { return t.getClassName(); }

    static void scan(byte[] data, final Set<String> classes, final Set<String> members, final Set<String> out) {
        ClassReader cr = new ClassReader(data);
        final String cls = cr.getClassName().replace('/', '.');
        cr.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override public MethodVisitor visitMethod(int acc, final String mname, String desc, String sig, String[] ex) {
                final String where = cls + "." + mname;
                return new MethodVisitor(Opcodes.ASM9) {
                    void cls(String internal) {
                        if (internal == null) return;
                        String c = Type.getObjectType(internal).getClassName();
                        if (classes.contains(c)) out.add(where + " -> class " + c);
                    }
                    @Override public void visitMethodInsn(int op, String owner, String n, String d, boolean itf) {
                        StringBuilder sb = new StringBuilder();
                        sb.append(pretty(Type.getReturnType(d))).append(' ').append(Type.getObjectType(owner).getClassName()).append('.').append(n).append('(');
                        Type[] args = Type.getArgumentTypes(d);
                        for (int i = 0; i < args.length; i++) { if (i > 0) sb.append(", "); sb.append(pretty(args[i])); }
                        sb.append(')');
                        if (members.contains(sb.toString())) out.add(where + " -> method " + sb);
                        else cls(owner);
                    }
                    @Override public void visitFieldInsn(int op, String owner, String n, String d) {
                        String f = pretty(Type.getType(d)) + " " + Type.getObjectType(owner).getClassName() + "." + n;
                        if (members.contains(f)) out.add(where + " -> field " + f);
                        else cls(owner);
                    }
                    @Override public void visitTypeInsn(int op, String type) { cls(type); }
                    @Override public void visitLdcInsn(Object v) { if (v instanceof Type && ((Type) v).getSort() == Type.OBJECT) cls(((Type) v).getInternalName()); }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        in.close();
        return b.toByteArray();
    }
}
