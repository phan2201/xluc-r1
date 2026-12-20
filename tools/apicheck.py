#!/usr/bin/env python3
"""Kiểm tra APK có gọi hàm nào mà Android 5.1 (API 22) không có không.

Gọi hàm không có -> app chết ngay (NoSuchMethodError / NoClassDefFoundError), như lỗi YouTube ở bản 1.8.
1) R8 TraceReferences tìm các hàm/lớp mà dex dùng nhưng Android 5.1 không có.
2) baksmali dịch ngược dex, liệt kê MỌI chỗ gọi tới chúng (TraceReferences chỉ in một chỗ).
Chỗ gọi trong bộ bổ sung Java (j$.*) hoặc trong phần thư viện không bao giờ chạy trên Android
(AWT, trình biên dịch Rhino, java.nio.file...) thì bỏ qua theo ALLOW; còn lại là lỗi -> dừng build.
Dùng: tools/apicheck.py <thư-mục-dex>
"""
import subprocess, sys, os, re, glob, shutil

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ALLOW = [
    'j$.',                                          # bộ bổ sung Java của Google (L8)
    'com.sun.jna.Native$AWT',                       # AWT trên máy tính
    'org.mozilla.javascript.optimizer.',            # Rhino dịch ra bytecode JVM; NewPipe chạy chế độ thông dịch
    'org.mozilla.javascript.JavaToJSONConverters',  # java.beans
    'org.mozilla.javascript.ThreadSafeSlotMapContainer',  # chỉ dùng khi bật FEATURE_THREAD_SAFE_OBJECTS
    'org.mozilla.javascript.engine.',               # javax.script
    'okhttp3.internal.platform.',                   # dò nền tảng (Conscrypt, Android 10, Java 9...) có kiểm tra trước
    'org.jsoup.helper.Re2jRegex',                   # thư viện re2j tùy chọn
    'org.jsoup.helper.DataUtil', 'org.jsoup.Jsoup', # đọc file qua java.nio.file.Path
    'okio.Okio',                                    # Okio.source/sink(Path)
    'kotlin.io.path.', 'kotlin.internal.jdk7.', 'kotlin.internal.jdk8.', 'kotlin.jdk7.',
    'kotlin.random.jdk8.', 'kotlin.collections.jdk8.', 'kotlin.streams.jdk8.', 'kotlin.text.jdk8.',
    'com.google.protobuf.UnsafeUtil$JvmMemoryAccessor',   # chỉ dùng trên JVM máy tính
    'androidx.media3.',    # Media3 1.8.1 (ExoPlayer) hỗ trợ chính thức Android 5.0: mã cho Android mới nằm trong
                           # nhánh kiểm tra SDK_INT / lớp $ApiNN; đã thử phát trên máy ảo Android 5.1
    'com.google.common.',  # Guava bản Android (hỗ trợ API 21): TempFileCreator chỉ dùng java.nio.file khi máy có
    'org.conscrypt.',      # Conscrypt 2.5.2 tự chọn nhánh theo phiên bản Android (Platform kiểm tra SDK);
                           # cùng bản R1BOX chạy trên R1; đã thử trên máy ảo Android 5.1 (SelfTest)
]
PRIM = {'void': 'V', 'boolean': 'Z', 'byte': 'B', 'char': 'C', 'short': 'S', 'int': 'I', 'long': 'J', 'float': 'F', 'double': 'D'}

def desc(t):
    t = t.strip(); arr = ''
    while t.endswith('[]'): arr += '['; t = t[:-2]
    return arr + (PRIM[t] if t in PRIM else 'L' + t.replace('.', '/') + ';')

def missing_refs(trace):
    classes, members = set(), set()
    for line in open(trace, encoding='utf-8', errors='replace'):
        line = re.sub(r'^Error: ', '', line.strip())
        i = line.find(' (referenced from:')
        if i < 0: continue
        s = line[:i]
        m = re.match(r'Missing class (\S+)$', s)
        if m: classes.add(desc(m.group(1))); continue
        m = re.match(r'Missing method (\S+) (\S+)\.([^.(]+)\((.*)\)$', s)
        if m:
            ret, owner, name, args = m.groups()
            a = ''.join(desc(x) for x in args.split(',') if x.strip())
            members.add('%s->%s(%s)%s' % (desc(owner), name, a, desc(ret))); continue
        m = re.match(r'Missing field (\S+) (\S+)\.([^.]+)$', s)
        if m:
            typ, owner, name = m.groups()
            members.add('%s->%s:%s' % (desc(owner), name, desc(typ)))
    return classes, members

def main():
    dexdir = sys.argv[1]
    lib = os.path.join(ROOT, 'tools/android/android-22.jar')
    r8 = os.path.join(ROOT, 'tools/android/r8.jar')
    trace = os.path.join(ROOT, 'build/trace22.txt')
    dexes = sorted(glob.glob(os.path.join(dexdir, 'classes*.dex')))
    cmd = ['java', '-cp', r8, 'com.android.tools.r8.tracereferences.TraceReferences', '--check', '--lib', lib]
    for d in dexes: cmd += ['--source', d]
    with open(trace, 'w') as f: subprocess.run(cmd, stdout=f, stderr=subprocess.STDOUT)
    classes, members = missing_refs(trace)
    smali = os.path.join(ROOT, 'build/smali')
    shutil.rmtree(smali, ignore_errors=True)
    for i, d in enumerate(dexes):
        subprocess.run(['java', '-jar', os.path.join(ROOT, 'tools/android/baksmali.jar'), 'd', d, '-o', os.path.join(smali, str(i))],
                       check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    ref_re = re.compile(r'(L[^;\s]+;->[^\s,]+)')
    cls_re = re.compile(r'(?:new-instance|const-class|check-cast|instance-of|new-array|filled-new-array)[^,]*,\s*(\[*L[^;\s]+;)')
    bad = set()
    for root, _, files in os.walk(smali):
        for fn in files:
            cur_cls, cur_m = '?', '?'
            for line in open(os.path.join(root, fn), encoding='utf-8', errors='replace'):
                s = line.strip()
                if s.startswith('.class'): cur_cls = s.split()[-1][1:-1].replace('/', '.'); continue
                if s.startswith('.method'): cur_m = s.split()[-1].split('(')[0]; continue
                if any(cur_cls.startswith(a) for a in ALLOW): break
                for r in ref_re.findall(s):
                    owner = r.split('->')[0]
                    if r.startswith('Ljava/lang/annotation/ElementType;->TYPE_USE'): continue   # chỉ là thông tin chú thích
                    if r in members or owner in classes: bad.add('%s.%s -> %s' % (cur_cls, cur_m, r))
                m = cls_re.search(s)
                if m and m.group(1).lstrip('[') in classes: bad.add('%s.%s -> %s' % (cur_cls, cur_m, m.group(1)))
    shutil.rmtree(smali, ignore_errors=True)
    if bad:
        print('LỖI: có %d chỗ gọi hàm mà Android 5.1 không có (app sẽ chết khi chạy tới):' % len(bad))
        for b in (sorted(bad) if os.environ.get('APICHECK_ALL') else sorted(bad)[:80]): print('   ', b)
        sys.exit(1)
    print('Kiểm tra Android 5.1: không có chỗ nào gọi hàm thiếu (%d hàm/lớp thiếu chỉ nằm ở phần không chạy)' % (len(classes) + len(members)))

main()
