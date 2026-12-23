package com.hp.zonejs;

import java.util.AbstractList;
import java.util.Collection;
import java.util.List;
import java.util.RandomAccess;

// Rhino 1.20.1 不能反射调用 JDK 非公开的不可变列表实现。公开只读视图，保留原来的快照语义。
public final class ZoneList<T> extends AbstractList<T> implements RandomAccess {
    private final List<T> snapshot;

    ZoneList(Collection<? extends T> values) {
        snapshot = List.copyOf(values);
    }

    @Override public T get(int index) { return snapshot.get(index); }
    @Override public int size() { return snapshot.size(); }
}
