package mianjingbay.forum.service.image.service;

import org.junit.jupiter.api.Test;
import java.io.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import static org.junit.jupiter.api.Assertions.*;

class ImageValidatorTest {
    @Test void checksContentAndBounds() throws Exception {
        for (String type : new String[]{"png","jpg","gif"}) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            ImageIO.write(new BufferedImage(12, 10, BufferedImage.TYPE_INT_RGB), type, buffer);
            assertEquals(type, ImageValidator.inspect(buffer.toByteArray()).type);
        }
        assertThrows(IOException.class, () -> ImageValidator.inspect(new byte[]{1,2,3}));
        assertThrows(IOException.class, () -> ImageValidator.readImage(new ByteArrayInputStream(new byte[5242881])));
        ByteArrayOutputStream wide = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(8193, 1, BufferedImage.TYPE_INT_RGB), "png", wide);
        assertThrows(IOException.class, () -> ImageValidator.inspect(wide.toByteArray()));
    }
}
