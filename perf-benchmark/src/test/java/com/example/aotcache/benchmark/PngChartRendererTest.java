package com.example.aotcache.benchmark;

import static com.example.aotcache.benchmark.PngChartRenderer.Mode.BASELINE;
import static com.example.aotcache.benchmark.PngChartRenderer.Mode.CACHED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.aotcache.benchmark.PngChartRenderer.Trial;
import java.awt.Color;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PngChartRendererTest {
    private static final int BASELINE_RGB = new Color(34, 101, 174).getRGB();
    private static final int CACHED_RGB = new Color(218, 91, 39).getRGB();

    @TempDir
    Path tempDir;

    @Test
    void rendersSingleModeInHeadlessEnvironment() throws IOException {
        assertThat(GraphicsEnvironment.isHeadless()).isTrue();
        var image = render(List.of(new Trial(BASELINE, 800, List.of(5.0, 3.0, 1.0))));

        assertThat(image.getWidth()).isPositive();
        assertThat(image.getHeight()).isPositive();
        assertThat(countColor(image, BASELINE_RGB, 150, 455)).isGreaterThan(0);
        assertThat(countColor(image, BASELINE_RGB, 580, 602)).isGreaterThan(0);
        assertThat(countColor(image, CACHED_RGB, 150, 455)).isZero();
    }

    @Test
    void rendersBothModesWithDistinctLatencyAndStartupMarks() throws IOException {
        var image = render(List.of(
                new Trial(BASELINE, 1000, List.of(8.0, 6.0, 4.0)),
                new Trial(CACHED, 500, List.of(3.0, 2.0, 1.0))));

        assertThat(countColor(image, BASELINE_RGB, 150, 455)).isGreaterThan(0);
        assertThat(countColor(image, CACHED_RGB, 150, 455)).isGreaterThan(0);
        assertThat(countColor(image, BASELINE_RGB, 580, 602)).isGreaterThan(0);
        assertThat(countColor(image, CACHED_RGB, 622, 644)).isGreaterThan(0);
    }

    @Test
    void rendersEmptyInputAndEmptySeries() throws IOException {
        var empty = render(List.of());
        var emptySeries = render(List.of(new Trial(CACHED, 0, List.of())));

        assertThat(empty.getWidth()).isPositive();
        assertThat(empty.getHeight()).isPositive();
        assertThat(emptySeries.getWidth()).isEqualTo(empty.getWidth());
        assertThat(countColor(emptySeries, CACHED_RGB, 150, 455)).isZero();
    }

    @Test
    void plotsASingleRequestEvenWhenTheOtherSeriesIsLonger() throws IOException {
        var image = render(List.of(
                new Trial(BASELINE, 10, List.of(5.0, 4.0)),
                new Trial(CACHED, 5, List.of(2.0))));

        assertThat(countColor(image, CACHED_RGB, 150, 455)).isGreaterThan(0);
    }

    @Test
    void rejectsInvalidMeasurementsAndDuplicateModes() {
        assertThatThrownBy(() -> new Trial(BASELINE, Double.NaN, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Trial(BASELINE, 1, List.of(-1.0)))
                .isInstanceOf(IllegalArgumentException.class);
        var trial = new Trial(BASELINE, 1, List.of());
        assertThatThrownBy(() -> PngChartRenderer.render(tempDir.resolve("duplicate.png"), List.of(trial, trial)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private BufferedImage render(List<Trial> trials) throws IOException {
        var file = tempDir.resolve("chart.png");
        PngChartRenderer.render(file, trials);
        var image = ImageIO.read(file.toFile());
        assertThat(image).isNotNull();
        return image;
    }

    private static int countColor(BufferedImage image, int color, int top, int bottom) {
        var count = 0;
        for (var y = top; y < bottom; y++) {
            for (var x = 110; x < 1140; x++) {
                if (image.getRGB(x, y) == color) {
                    count++;
                }
            }
        }
        return count;
    }
}
