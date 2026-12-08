# globs-etcd cookbook

`org.globsframework:globs-etcd` — publish Globs into **etcd** and subscribe to their changes, to propagate
configuration and slowly-changing state between microservices (not a data cache — use Redis for that). Read
the core cookbook first. Every snippet that does not need a cluster is executed by
`src/test/java/org/globsframework/shared/doc/CookbookTest.java` (through `InMemorySharedDataAccess`): keep
the two in sync.

```java
import org.globsframework.shared.*;              // SharedDataAccess, EtcDSharedDataAccess, InMemorySharedDataAccess
import org.globsframework.shared.model.PathIndex;  // etcd key segments
```

## Declaring the key

The fields annotated `PathIndex` form the etcd key, in the order they declare, under a first segment that is
the type's name:

```java
shop       = builder.declareStringField("shop", FieldNumber.create(1), PathIndex.create(1));
workerName = builder.declareStringField("workerName", FieldNumber.create(2), PathIndex.create(2));
num        = builder.declareIntegerField("num", FieldNumber.create(3), PathIndex.create(3));
someData   = builder.declareStringField("someData", FieldNumber.create(4));
// Data1 with shop=mg.free.fr, workerName=w1, num=1  →  key "…/Data1/mg.free.fr/w1/1/"
```

Every key ends with the separator (`/…/Data1/mg.free.fr/w1/1/`), so a prefix query always stops at a segment
boundary: `getUnder(type, {shop: "billing"})` returns `…/Data1/billing/…` but not `…/Data1/billing-eu/…`.

A listener can watch a whole `GlobType` or any **prefix** of the key, in that order — there is no way to
listen on the last segment alone.

## Publishing and listening

```java
Client client = Client.builder().endpoints(ETCD).build();          // io.etcd jetcd client
SharedDataAccess access = EtcDSharedDataAccess.createBin(client);  // or createJson(client), TLV needs FieldNumber on every field

MutableGlob data = Data1.TYPE.instantiate()
        .set(Data1.shop, "mg.free.fr").set(Data1.workerName, "w1").set(Data1.num, 1)
        .set(Data1.someData, "blabla");
access.register(data).join();                                       // publish

CompletableFuture<Glob> seen = new CompletableFuture<>();
SharedDataAccess.ListenerCtrl ctrl = access.listen(Data1.TYPE, new SharedDataAccess.Listener() {
    public void put(Glob glob) { seen.complete(glob); }
    public void delete(Glob glob) { }
}, data);                                                           // listen from this key
Glob glob = seen.join();
access.end();
```

The rest of `SharedDataAccess`:

| Method | Purpose |
| --- | --- |
| `get(type, path)` / `getUnder(type, path)` | one value, or every value under a key prefix |
| `getAndListenUnder(type, path, pastData, listener)` | current content *then* changes, no gap |
| `listen` / `listenUnder` | changes only; return a `ListenerCtrl` to close |
| `delete(type, values)` | remove a key |
| `registerWithLease(glob, duration)` / `createLease` / `createAutoLease` | a value that disappears when its holder stops renewing (`UnLeaser.touch()` renews) |
| `registerForLeaderShip(glob, listener)` | leader election: `youAreTheLeader()` / `youAreNotTheLeaderAnyMore()` |

## Without a cluster

`new InMemorySharedDataAccess()` implements the same `SharedDataAccess` interface in-process — for tests and
single-process deployments:

```java
SharedDataAccess access = new InMemorySharedDataAccess();
access.register(data).join();
Glob back = access.getUnder(Data1.TYPE, FieldValues.EMPTY).join().get(0);   // everything under the root prefix
```

## Pitfalls

- `createBin` (TLV, globs-bin-serialisation) requires a `FieldNumber` on **every** field; `createJson` does
  not.
- The test suite talks to a real etcd at `http://localhost:2379`; start one first, or use
  `InMemorySharedDataAccess`. The pom pins `netty-bom` 4.2.16.Final: jetcd mixes grpc-netty 1.84 (netty 4.2)
  with vertx-core 4.5 (netty 4.1), and the unaligned mix crashes at runtime with
  `NoClassDefFoundError: io/netty/util/LeakPresenceDetector`.
