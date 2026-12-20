package org.mtr.catenarytool.generation;

import java.util.ArrayList;
import java.util.List;

/**
 * 服务端向客户端回报的生成/回滚进度。
 */
public final class GenerationStatus {
    public String type = "place";
    public String message = "";
    public String messageKey = "";
    public List<String> messageArgs = new ArrayList<>();
    public boolean done;
    public boolean success;
    public boolean progress;
    public long batchId = -1L;
    public int placed;
    public int total;
    public int skipped;
    public int restored;
}
