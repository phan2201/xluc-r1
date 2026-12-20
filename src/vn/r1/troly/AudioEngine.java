package vn.r1.troly;

/** Bộ phát âm thanh: ExoPlayer (mặc định) hoặc MediaPlayer của Android (dự phòng). Mọi lệnh đều không chặn. */
interface AudioEngine {
    /** Sự kiện của bài đang mở; token để bỏ qua sự kiện của bài cũ. */
    interface Callbacks {
        void onReady(int token);
        void onEnd(int token);
        void onError(int token, String msg);
    }

    void setCallbacks(Callbacks c);
    void open(int token, String url);       // mở và phát khi sẵn sàng
    void pause();
    void resume();
    void stop();
    void seek(long ms);
    /** Đổi tốc độ phát; false nếu bộ phát này không đổi được. */
    boolean setSpeed(float speed);
    void setVolume(float v);
    long position();
    long duration();                         // 0 = không rõ (radio trực tiếp)
    String name();
}
