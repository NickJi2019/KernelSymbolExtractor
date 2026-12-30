package example;

import static org.junit.Assert.*;

import android.app.Instrumentation;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.test.platform.app.InstrumentationRegistry;
import io.github.nickji2019.kernelsymbolextractor.api.execution.ExtractionProgress;
import io.github.nickji2019.kernelsymbolextractor.api.execution.ExtractionStage;
import io.github.nickji2019.kernelsymbolextractor.api.execution.ExtractionState;
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.OptionalLong;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.FutureTask;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** Hold result delivery separately from extraction to exercise late callbacks on real views. */
public final class LookupUiTest {
    private final Instrumentation app = InstrumentationRegistry.getInstrumentation();
    private final BlockingQueue<Runnable> results = new LinkedBlockingQueue<>();
    private ProgressBar bar;
    private TextView label;
    private Button cancel;
    private LookupUi ui;

    @Before public void createViews() {
        app.runOnMainSync(() -> {
            var context = app.getTargetContext();
            bar = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
            label = new TextView(context);
            cancel = new Button(context);
            ui = new LookupUi(bar, label, cancel, results::add);
        });
    }

    @After public void stop() {
        app.runOnMainSync(ui::stop);
    }

    private static KernelSource map(String address) {
        byte[] data = (address + " T example_start\n").getBytes(StandardCharsets.US_ASCII);
        return KernelSource.systemMap(ByteBuffer.wrap(data));
    }

    private static KernelSource faultSource(ArtifactSource source) {
        return KernelSourceAccess.create(SourceKind.SYSTEM_MAP, source, null, AddressSpace.STATIC_VIRTUAL);
    }

    private Runnable nextResult() throws InterruptedException {
        var result = results.poll(10, TimeUnit.SECONDS);
        assertNotNull("No result submitted", result);
        return result;
    }

    private record Screen(String text, boolean enabled, boolean indeterminate,
                          int progress, int visibility) {}

    private Screen screen() throws Exception {
        var read = new FutureTask<>(() -> new Screen(label.getText().toString(),
                cancel.isEnabled(), bar.isIndeterminate(), bar.getProgress(), bar.getVisibility()));
        app.runOnMainSync(read);
        return read.get();
    }

    @Test public void runningProgressNeverRoundsUpToCompletion() throws Exception {
        var p = new ExtractionProgress(1, ExtractionState.RUNNING, ExtractionStage.CLEANING,
                false, 200, OptionalLong.of(201), List.of());
        app.runOnMainSync(() -> ui.render(p));
        assertEquals(new Screen("CLEANING", true, false, 99, View.VISIBLE), screen());
    }

    private CountDownLatch startBlockedLookup() throws Exception {
        var entered = new CountDownLatch(1);
        var interrupted = new CountDownLatch(1);
        app.runOnMainSync(() -> ui.start(faultSource(() -> {
            entered.countDown();
            try {
                new CountDownLatch(1).await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                interrupted.countDown();
                Thread.currentThread().interrupt();
            }
            return KernelSourceAccess.open(map("0000000000001020"));
        })));
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        return interrupted;
    }

    @Test public void leavingScreenCancelsActiveLookup() throws Exception {
        var interrupted = startBlockedLookup();
        app.runOnMainSync(ui::stop);
        assertTrue(interrupted.await(5, TimeUnit.SECONDS));
        assertFalse(screen().enabled());
        assertEquals(View.GONE, screen().visibility());
    }

    @Test public void cancelDuringPreparation() throws Exception {
        var interrupted = startBlockedLookup();
        assertTrue(screen().indeterminate());
        assertTrue(screen().enabled());
        assertTrue(results.isEmpty());
        app.runOnMainSync(cancel::performClick);
        assertTrue(interrupted.await(5, TimeUnit.SECONDS));
        nextResult().run();
        assertEquals("Cancelled", screen().text());
        assertEquals(View.GONE, screen().visibility());
        assertFalse(screen().enabled());
    }

    @Test public void newerLookupWinsEvenIfOldResultArrivesLast() throws Exception {
        app.runOnMainSync(() -> ui.start(map("0000000000001000")));
        Runnable old = nextResult();
        app.runOnMainSync(() -> ui.start(map("0000000000001020")));
        nextResult().run();
        assertEquals("0x1020", screen().text());
        old.run();
        assertEquals("0x1020", screen().text());
    }

    @Test public void leavingScreenIgnoresQueuedResult() throws Exception {
        app.runOnMainSync(() -> ui.start(map("0000000000001020")));
        Runnable old = nextResult();
        app.runOnMainSync(() -> {
            ui.stop();
            label.setText("Other screen");
        });
        old.run();
        assertEquals("Other screen", screen().text());
        assertEquals(View.GONE, screen().visibility());
    }

    @Test public void failureBeforePlanningHidesProgress() throws Exception {
        app.runOnMainSync(() -> ui.start(faultSource(() -> { throw new IOException("Unreadable map"); })));
        nextResult().run();
        assertEquals("FAILED", screen().text());
        assertEquals(View.GONE, screen().visibility());
    }
}
