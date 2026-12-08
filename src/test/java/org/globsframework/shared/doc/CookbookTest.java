package org.globsframework.shared.doc;

import org.globsframework.core.metamodel.GlobType;
import org.globsframework.core.metamodel.GlobTypeBuilder;
import org.globsframework.core.metamodel.GlobTypeBuilderFactory;
import org.globsframework.core.metamodel.fields.IntegerField;
import org.globsframework.core.metamodel.fields.StringField;
import org.globsframework.core.model.FieldValues;
import org.globsframework.core.model.FieldValuesBuilder;
import org.globsframework.core.model.Glob;
import org.globsframework.core.model.MutableGlob;
import org.globsframework.shared.EtcDSharedDataAccess;
import org.globsframework.shared.InMemorySharedDataAccess;
import org.globsframework.shared.SharedDataAccess;
import org.globsframework.shared.model.PathIndex;
import org.globsframework.serialisation.model.FieldNumber;
import org.junit.Test;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/**
 * Executes the cluster-free snippets of {@code doc/cookbook.md}, through {@link InMemorySharedDataAccess}.
 * When one of them changes, change the other.
 */
public class CookbookTest {

    public static class Data1 {
        public static final GlobType TYPE;
        public static final StringField SHOP;
        public static final StringField WORKER_NAME;
        public static final IntegerField NUM;
        public static final StringField SOME_DATA;

        static {
            GlobTypeBuilder builder = GlobTypeBuilderFactory.create("Data1");
            SHOP = builder.declareStringField("shop", FieldNumber.create(1), PathIndex.create(1));
            WORKER_NAME = builder.declareStringField("workerName", FieldNumber.create(2), PathIndex.create(2));
            NUM = builder.declareIntegerField("num", FieldNumber.create(3), PathIndex.create(3));
            SOME_DATA = builder.declareStringField("someData", FieldNumber.create(4));
            TYPE = builder.build();
        }
    }

    private static MutableGlob data() {
        return Data1.TYPE.instantiate()
                .set(Data1.SHOP, "mg.free.fr").set(Data1.WORKER_NAME, "w1").set(Data1.NUM, 1)
                .set(Data1.SOME_DATA, "blabla");
    }

    @Test
    public void registerThenGet() throws Exception {
        SharedDataAccess access = new InMemorySharedDataAccess();
        access.register(data()).get(1, TimeUnit.MINUTES);

        Glob back = access.getUnder(Data1.TYPE, FieldValues.EMPTY).get(1, TimeUnit.MINUTES).get(0);
        assertEquals("blabla", back.get(Data1.SOME_DATA));
        assertEquals("mg.free.fr", back.get(Data1.SHOP));
    }

    @Test
    public void listenSeesPuts() throws Exception {
        SharedDataAccess access = new InMemorySharedDataAccess();
        CompletableFuture<Glob> seen = new CompletableFuture<>();
        SharedDataAccess.ListenerCtrl ctrl = access.listen(Data1.TYPE, new SharedDataAccess.Listener() {
            public void put(Glob glob) { seen.complete(glob); }
            public void delete(Glob glob) { }
        }, data());
        try {
            access.register(data()).join();
            Glob glob = seen.get(5, TimeUnit.SECONDS);
            assertEquals("blabla", glob.get(Data1.SOME_DATA));
        } finally {
            ctrl.close();
        }
    }

    @Test
    public void keyIsBuiltFromPathIndexFields() {
        // /Data1/mg.free.fr/w1/1/ : type name, then the PathIndex fields in order, terminated by a separator
        MutableGlob data = data();
        StringBuilder sb = new StringBuilder("/" + Data1.TYPE.getName());
        for (org.globsframework.core.metamodel.fields.Field f : Data1.TYPE.getFields()) {
            if (f.hasAnnotation(PathIndex.KEY)) {
                sb.append('/').append(data.getValue(f));
            }
        }
        sb.append('/');
        assertEquals("/Data1/mg.free.fr/w1/1/", sb.toString());
        assertEquals(sb.toString(), EtcDSharedDataAccess.extractPath(null, data, Data1.TYPE, "/"));
    }

    @Test
    public void getUnderStopsAtSegmentBoundary() throws Exception {
        SharedDataAccess access = new InMemorySharedDataAccess();
        access.register(Data1.TYPE.instantiate()
                .set(Data1.SHOP, "billing").set(Data1.WORKER_NAME, "w1").set(Data1.NUM, 1)
                .set(Data1.SOME_DATA, "b")).join();
        access.register(Data1.TYPE.instantiate()
                .set(Data1.SHOP, "billing-eu").set(Data1.WORKER_NAME, "w1").set(Data1.NUM, 1)
                .set(Data1.SOME_DATA, "eu")).join();

        List<Glob> under = access.getUnder(Data1.TYPE,
                FieldValuesBuilder.init().set(Data1.SHOP, "billing").get()).get(1, TimeUnit.MINUTES);
        assertEquals(1, under.size());
        assertEquals("b", under.get(0).get(Data1.SOME_DATA));
    }
}
