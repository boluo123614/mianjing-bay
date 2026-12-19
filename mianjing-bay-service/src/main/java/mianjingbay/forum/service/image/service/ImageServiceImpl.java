package mianjingbay.forum.service.image.service;

import com.github.hui.quick.plugin.base.file.FileReadUtil;
import mianjingbay.forum.api.model.exception.ExceptionUtil;
import mianjingbay.forum.api.model.vo.constants.StatusEnum;
import mianjingbay.forum.core.async.AsyncExecute;
import mianjingbay.forum.core.async.AsyncUtil;
import mianjingbay.forum.core.mdc.MdcDot;
import mianjingbay.forum.core.util.MdImgLoader;
import mianjingbay.forum.service.image.oss.ImageUploader;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;

import javax.servlet.http.HttpServletRequest;
import java.io.*;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * @author LouZai
 * @date 2022/9/7
 */
@Slf4j
@Service
public class ImageServiceImpl implements ImageService {

    @Autowired
    private ImageUploader imageUploader;

    /**
     * 外网图片转存缓存
     */
    private Cache<String, String> imgReplaceCache = CacheBuilder
            .newBuilder()
            .maximumSize(300)
            .expireAfterWrite(5, TimeUnit.MINUTES)
            .build();

    @Override
    public String saveImg(HttpServletRequest request) {
        MultipartFile file = null;
        if (request instanceof MultipartHttpServletRequest) {
            file = ((MultipartHttpServletRequest) request).getFile("image");
        }
        if (file == null) {
            throw ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, "缺少需要上传的图片");
        }

        try (InputStream input = file.getInputStream()) {
            return storeImage(input);
        } catch (IOException e) {
            throw ExceptionUtil.of(StatusEnum.UPLOAD_PIC_FAILED);
        }
    }

    /**
     * 外网图片转存
     *
     * @param img
     * @return
     */
    @Override
    public String saveImg(String img) {
        if (imageUploader.uploadIgnore(img)) {
            // 已经转存过，不需要再次转存；非http图片，不处理
            return img;
        }

        try (InputStream input = FileReadUtil.getStreamByFileName(img)) {
            String ans = storeImage(input);
            return StringUtils.isBlank(ans) ? buildUploadFailImgUrl(img) : ans;
        } catch (Exception e) {
            log.warn("转存图片失败: {}", e.getClass().getSimpleName());
            return buildUploadFailImgUrl(img);
        }
    }

    /**
     * 外网图片自动转存，添加了执行日志，超时限制；避免出现因为超时导致发布文章异常
     *
     * @param content
     * @return
     */
    @Override
    @MdcDot
    @AsyncExecute(timeOutRsp = "#content")
    public String mdImgReplace(String content) {
        List<MdImgLoader.MdImg> imgList = MdImgLoader.loadImgs(content);
        if (CollectionUtils.isEmpty(imgList)) {
            return content;
        }

        if (imgList.size() == 1) {
            // 只有一张图片时，没有必要走异步，直接转存并返回
            MdImgLoader.MdImg img = imgList.get(0);
            String newImg = saveImg(img.getUrl());
            return StringUtils.replace(content, img.getOrigin(), "![" + img.getDesc() + "](" + newImg + ")");
        }

        // 超过1张图片时，做并发的图片转存，提升性能
        Map<MdImgLoader.MdImg, String> imgReplaceMap =  new ConcurrentHashMap<>();
        try(AsyncUtil.CompletableFutureBridge bridge = AsyncUtil.concurrentExecutor("MdImgReplace")) {
            for (MdImgLoader.MdImg img : imgList) {
                bridge.async(() -> {
                    imgReplaceMap.put(img, saveImg(img.getUrl()));
                }, img.getUrl());
            }
        }

        // 图片替换
        for (Map.Entry<MdImgLoader.MdImg, String> entry : imgReplaceMap.entrySet()) {
            MdImgLoader.MdImg img = entry.getKey();
            String newImg = entry.getValue();
            content = StringUtils.replace(content, img.getOrigin(), "![" + img.getDesc() + "](" + newImg + ")");
        }
        return content;
    }

    private String buildUploadFailImgUrl(String img) {
        return img.contains("saveError") ? img : img + "?&cause=saveError!";
    }

    private String storeImage(InputStream input) throws IOException {
        byte[] bytes = ImageValidator.readImage(input);
        String type = ImageValidator.inspect(bytes).type;
        String digest = com.google.common.hash.Hashing.sha256().hashBytes(bytes).toString();
        String cached = imgReplaceCache.getIfPresent(digest);
        if (StringUtils.isNotBlank(cached)) return cached;
        String url = imageUploader.upload(new ByteArrayInputStream(bytes), type);
        if (StringUtils.isNotBlank(url)) imgReplaceCache.put(digest, url);
        return url;
    }
}
