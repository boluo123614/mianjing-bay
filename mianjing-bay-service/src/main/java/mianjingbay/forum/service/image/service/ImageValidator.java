package mianjingbay.forum.service.image.service;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.*;
import java.util.Iterator;
import java.util.Locale;
import java.awt.image.BufferedImage;

public final class ImageValidator {
    private ImageValidator() { }

    public static BufferedImage decode(InputStream input) throws IOException {
        return inspect(readImage(input)).image;
    }

    static final class Decoded {
        final String type;
        final BufferedImage image;

        Decoded(String type, BufferedImage image) {
            this.type = type;
            this.image = image;
        }
    }

    static byte[] readImage(InputStream input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int n; (n = input.read(buffer)) != -1; ) {
            if (out.size() + n > 5 * 1024 * 1024) throw new IOException("图片超过 5 MB");
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    // 先读取尺寸，限制解码内存。后缀由实际内容决定，不信任客户端声明或远程 URL。
    static Decoded inspect(byte[] bytes) throws IOException {
        try (MemoryCacheImageInputStream stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new IOException("无法识别图片格式");
            ImageReader reader = readers.next();
            try {
                String type = reader.getFormatName().toLowerCase(Locale.ROOT);
                if ("jpeg".equals(type)) type = "jpg";
                if (!type.matches("jpg|png|gif|webp")) throw new IOException("不支持的图片格式");
                reader.setInput(stream, true, true);
                int w = reader.getWidth(0), h = reader.getHeight(0);
                if (w <= 0 || h <= 0 || w > 8192 || h > 8192 || (long) w * h > 16000000) {
                    throw new IOException("图片尺寸超出限制");
                }
                BufferedImage image = reader.read(0);
                if (image == null) throw new IOException("图片解码失败");
                return new Decoded(type, image);
            } finally {
                reader.dispose();
            }
        }
    }
}
