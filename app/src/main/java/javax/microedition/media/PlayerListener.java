package javax.microedition.media;

public interface PlayerListener {
    String STARTED = "started";
    String STOPPED = "stopped";
    String END_OF_MEDIA = "endOfMedia";
    String DURATION_UPDATED = "durationUpdated";
    String DEVICE_AVAILABLE = "deviceAvailable";
    String DEVICE_UNAVAILABLE = "deviceUnavailable";
    String VOLUME_CHANGED = "volumeChanged";
    String CLOSED = "closed";
    String ERROR = "error";
    String RECORD_STARTED = "recordStarted";
    String RECORD_STOPPED = "recordStopped";
    String RECORD_ERROR = "recordError";
    String BUFFERING_STARTED = "bufferingStarted";
    String BUFFERING_STOPPED = "bufferingStopped";
    String STOPPED_AT_TIME = "stoppedAtTime";
    String SIZE_CHANGED = "sizeChanged";

    void playerUpdate(Player player, String event, Object eventData);
}
