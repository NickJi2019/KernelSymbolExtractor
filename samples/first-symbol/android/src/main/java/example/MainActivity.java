package example;

import android.app.Activity;
import example.firstsymbol.R;
import android.os.Bundle;
import android.widget.TextView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView view = new TextView(this);
        setContentView(view);
        showSymbol(worker, view);
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    void showSymbol(java.util.concurrent.Executor worker, android.widget.TextView view) {
        var assets = getApplicationContext().getAssets();
        worker.execute(() -> {
            try (var in = assets.open("System.map");
                 var out = new java.io.ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    out.write(buffer, 0, count);
                }
                var source = FirstSymbol.snapshot(out.toByteArray());
                String answer = FirstSymbol.lookup(source, "example_start");
                view.post(() -> view.setText(answer));
            } catch (io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionCancelledException cancelled) {
                return;
            } catch (io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionException error) {
                view.post(() -> view.setText(R.string.analysis_failed));
            } catch (java.io.IOException error) {
                view.post(() -> view.setText(R.string.read_failed));
            }
        });
    }
}
