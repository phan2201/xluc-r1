package vn.r1.troly;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;

/** Bộ tải mạng cho thư viện NewPipeExtractor (dùng OkHttp + chứng chỉ gốc mới của app). */
public final class NpDownloader extends Downloader {
    static final String UA = "Mozilla/5.0 (Windows NT 10.0; rv:128.0) Gecko/20100101 Firefox/128.0";
    final OkHttpClient client;

    public NpDownloader() {
        Tls.install();
        OkHttpClient.Builder b = new OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS);
        if (Tls.socketFactory != null) b.sslSocketFactory(Tls.socketFactory, Tls.trustManager);
        client = b.build();
    }

    @Override public Response execute(Request r) throws IOException, ReCaptchaException {
        RequestBody body = null;
        byte[] data = r.dataToSend();
        if (data != null) body = RequestBody.create(null, data);
        else if ("POST".equals(r.httpMethod())) body = RequestBody.create(null, new byte[0]);
        okhttp3.Request.Builder rb = new okhttp3.Request.Builder().url(r.url()).method(r.httpMethod(), body)
                .header("User-Agent", UA);
        for (Map.Entry<String, List<String>> h : r.headers().entrySet()) {
            rb.removeHeader(h.getKey());
            for (String v : h.getValue()) rb.addHeader(h.getKey(), v);
        }
        okhttp3.Response resp = client.newCall(rb.build()).execute();
        try {
            if (resp.code() == 429) throw new ReCaptchaException("YouTube yêu cầu xác minh (quá nhiều lượt)", r.url());
            ResponseBody rbody = resp.body();
            String text = rbody == null ? "" : rbody.string();
            return new Response(resp.code(), resp.message(), resp.headers().toMultimap(), text, resp.request().url().toString());
        } finally {
            resp.close();
        }
    }
}
