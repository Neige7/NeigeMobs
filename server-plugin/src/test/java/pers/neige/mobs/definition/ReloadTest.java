package pers.neige.mobs.definition;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.NonNull;
import lombok.val;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ReloadTest {
    @Test
    void readsOnWorkerAndResolvesItemsAtPublication(@TempDir @NonNull Path folder) throws IOException {
        val file = Files.createDirectories(folder.resolve("mobs")).resolve("a.yml");
        Files.writeString(file, "test:a:\n  type: zombie\n  params:\n    item: blade\n");
        val worker = new ArrayDeque<Runnable>();
        val owner = new ArrayDeque<Runnable>();
        val exists = new AtomicBoolean(true);
        val store = new DefinitionStore(folder, Map.of("item", name -> exists.get()));
        assertTrue(store.reload().get("applied").getAsBoolean());
        val active = store.getActive();
        val result = store.reloadAsync(worker::add, owner::add);
        assertFalse(result.isDone());
        assertEquals("BUSY", store.reloadAsync(worker::add, owner::add).join().get("code").getAsString());
        worker.remove().run();
        assertFalse(result.isDone());
        exists.set(false);
        owner.remove().run();
        assertTrue(result.join().toString().contains("UNKNOWN_REFERENCE"));
        assertSame(active, store.getActive());
        exists.set(true);
        val old = store.reloadAsync(Runnable::run, owner::add);
        Files.writeString(file, "test:b:\n  type: zombie\n");
        store.reload();
        owner.remove().run();
        assertEquals("SUPERSEDED", old.join().get("code").getAsString());
        assertTrue(store.getActive().getMobs().containsKey("test:b"));
        val pending = store.reloadAsync(Runnable::run, owner::add);
        store.close();
        owner.remove().run();
        assertEquals("DISABLED", pending.join().get("code").getAsString());
    }

    @Test
    void recoversFromIoAndDispatchFailure(@TempDir @NonNull Path folder) throws IOException {
        val store = new DefinitionStore(folder, Map.of());
        assertFalse(store.reloadAsync(Runnable::run, Runnable::run).join().get("applied").getAsBoolean());
        Files.writeString(Files.createDirectories(folder.resolve("mobs")).resolve("a.yml"), "test:a:\n  type: zombie\n");
        assertFalse(store.reloadAsync(Runnable::run, work -> { throw new IllegalStateException(); })
                .join().get("applied").getAsBoolean());
        assertTrue(store.reloadAsync(Runnable::run, Runnable::run).join().get("applied").getAsBoolean());
        val active = store.getActive();
        Files.writeString(folder.resolve("mobs/a.yml"), "test:a:\n  type: oops\n");
        assertFalse(store.reloadAsync(Runnable::run, Runnable::run).join().get("applied").getAsBoolean());
        assertSame(active, store.getActive());
    }
}
