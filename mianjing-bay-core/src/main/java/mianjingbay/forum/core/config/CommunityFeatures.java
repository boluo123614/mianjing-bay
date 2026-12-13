package mianjingbay.forum.core.config;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** 启动时选择可选入口，后台模型配置或已有视频播放凭据不代表开放新业务。 */
@Component
public class CommunityFeatures {
    public static final String AI = "mianjing-bay.features.ai-interactions-enabled";
    public static final String UPLOAD = "mianjing-bay.features.vod-upload-enabled";
    private final boolean aiEnabled;
    private final boolean vodUploadEnabled;

    public CommunityFeatures(Environment environment, AliVodProperties vod) {
        aiEnabled = "true".equalsIgnoreCase(environment.getProperty(AI));
        vodUploadEnabled = "true".equalsIgnoreCase(environment.getProperty(UPLOAD))
                && Boolean.TRUE.equals(vod.getEnabled());
    }

    public boolean isAiEnabled() {
        return aiEnabled;
    }

    public boolean isVodUploadEnabled() {
        return vodUploadEnabled;
    }
}
