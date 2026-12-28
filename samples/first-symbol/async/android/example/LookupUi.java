package example;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionCancelledException;
import io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionException;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.execution.ExtractionProgress;
import io.github.nickji2019.kernelsymbolextractor.api.execution.ExtractionState;
import io.github.nickji2019.kernelsymbolextractor.api.execution.ExtractionTask;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/** One screen's symbol lookup. Construct, start and stop on the main thread. */
public final class LookupUi {
    private static final FactQuery.SymbolLookup QUERY =
            FactQuery.symbol("example_start", AddressSpace.STATIC_VIRTUAL);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable refresh = this::refresh;
    private final ProgressBar bar;
    private final TextView label;
    private final Button cancel;
    private final Executor worker;
    private ExtractionTask current;
    private long revision;

    /** Supply a horizontal bar and an application-managed background executor. */
    public LookupUi(ProgressBar bar, TextView label, Button cancel, Executor worker) {
        this.bar = bar;
        this.label = label;
        this.cancel = cancel;
        this.worker = worker;
        bar.setMax(100);
        cancel.setOnClickListener(v -> {
            if (current != null && current.cancel()) cancel.setEnabled(false);
        });
        stop();
    }

    /** Use an independent snapshot for each lookup. */
    public void start(ArtifactSource map) {
        stop();
        try {
            current = KernelExtractors.extractAsync(KernelSource.systemMap(map), QUERY);
        } catch (ModelConstructionException | KernelExtractionException
                | KernelExtractionCancelledException startup) {
            label.setText("Could not start lookup");
            return;
        }
        revision = -1;
        label.setText("Starting");
        refresh();
    }

    private void refresh() {
        var task = current;
        if (task == null) return;
        var p = task.progress();
        if (p.state() == ExtractionState.RUNNING) {
            if (revision != p.revision()) {
                revision = p.revision();
                render(p);
            }
            main.postDelayed(refresh, 100);
            return;
        }

        // No refresh is pending. Only the result handler displays the outcome.
        cancel.setEnabled(false);
        try {
            worker.execute(() -> {
                String answer = readResult(task);
                main.post(() -> finish(task, answer));
            });
        } catch (RejectedExecutionException unavailable) {
            finish(task, "Result worker unavailable");
        }
    }

    void render(ExtractionProgress p) {
        bar.setVisibility(View.VISIBLE);
        bar.setIndeterminate(p.totalUnits().isEmpty());
        if (p.totalUnits().isPresent()) {
            double ratio = (double) p.completedUnits() / p.totalUnits().getAsLong();
            bar.setProgress(Math.min(99, (int) (ratio * 100)));
        }
        cancel.setEnabled(!p.cancellationRequested());
        label.setText(p.cancellationRequested() ? "Cancelling" : p.stage().name());
    }

    private static String readResult(ExtractionTask task) {
        try {
            var result = task.await().result(QUERY);
            if (!result.usable()) return result.state().name();
            long bits = result.candidates().get(0).value().value().toBits();
            return "0x" + Long.toUnsignedString(bits, 16);
        } catch (KernelExtractionCancelledException cancelled) {
            return "Cancelled";
        } catch (KernelExtractionException failure) {
            return failure.terminalKind().name();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return "Wait interrupted";
        }
    }

    private void finish(ExtractionTask task, String answer) {
        if (current != task) return;
        current = null;
        bar.setVisibility(View.GONE);
        label.setText(answer);
    }

    /** Stop refreshing and discard late results when leaving the screen. */
    public void stop() {
        main.removeCallbacks(refresh);
        if (current != null) current.cancel();
        current = null;
        cancel.setEnabled(false);
        bar.setVisibility(View.GONE);
    }
}
