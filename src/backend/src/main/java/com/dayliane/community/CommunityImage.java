package com.dayliane.community;

import com.dayliane.common.BusinessException;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.Base64;
import java.util.Set;

/** Store only decoded pixels. Never persist a file name, EXIF metadata or the original upload. */
final class CommunityImage {
    private CommunityImage() {}

    static byte[] encode(String input) {
        if (input == null || input.isBlank()) return null;
        if (input.length() > 4 * 1024 * 1024) throw invalid();
        try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(input)))) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw invalid();
            var reader = readers.next();
            try {
                if (!Set.of("JPEG", "PNG").contains(reader.getFormatName().toUpperCase(java.util.Locale.ROOT))) throw invalid();
                reader.setInput(stream, true, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width < 1 || height < 1 || width > 8192 || height > 8192 || (long)width * height > 12000000) throw invalid();
                double scale = Math.min(1d, 1600d / Math.max(width, height));
                var output = new BufferedImage(Math.max(1, (int)(width * scale)), Math.max(1, (int)(height * scale)), BufferedImage.TYPE_INT_RGB);
                var g = output.createGraphics();
                try {
                    g.drawImage(reader.read(0), 0, 0, output.getWidth(), output.getHeight(), java.awt.Color.WHITE, null);
                } finally { g.dispose(); }
                var bytes = new ByteArrayOutputStream();
                if (!ImageIO.write(output, "jpeg", bytes)) throw invalid();
                return bytes.toByteArray();
            } finally { reader.dispose(); }
        } catch (IOException | IllegalArgumentException e) {
            throw invalid();
        }
    }

    static byte[] sheet(java.util.List<byte[]> photos) {
        int cols = photos.size() <= 4 ? 2 : 3;
        int size = 600;
        var output = new BufferedImage(cols * size, ((photos.size()+cols-1)/cols)*size, BufferedImage.TYPE_INT_RGB);
        var g = output.createGraphics();
        try {
            g.setColor(java.awt.Color.WHITE);
            g.fillRect(0,0,output.getWidth(),output.getHeight());
            for (int i=0; i<photos.size(); i++) {
                var photo = ImageIO.read(new ByteArrayInputStream(photos.get(i)));
                double scale = (size-8d)/Math.max(photo.getWidth(),photo.getHeight());
                int w=Math.max(1,(int)(photo.getWidth()*scale)), h=Math.max(1,(int)(photo.getHeight()*scale));
                g.drawImage(photo,i%cols*size+(size-w)/2,i/cols*size+(size-h)/2,w,h,null);
            }
            var bytes = new ByteArrayOutputStream();
            ImageIO.write(output,"jpeg",bytes);
            return bytes.toByteArray();
        } catch (IOException e) {
            throw invalid();
        } finally { g.dispose(); }
    }

    private static BusinessException invalid() {
        return new BusinessException(400, "请使用有效的 JPG 或 PNG 图片，最大 3 MB、1200 万像素，单边不超过 8192 像素");
    }
}
