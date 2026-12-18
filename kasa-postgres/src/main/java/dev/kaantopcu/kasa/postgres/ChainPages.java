package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.ledger.ChainRecord;

import java.util.Collections;
import java.util.Iterator;
import java.util.NoSuchElementException;

final class ChainPages implements Iterable<ChainRecord> {

    private final Sql sql;
    private final int pageSize;

    ChainPages(Sql sql, int pageSize) {
        this.sql = sql;
        this.pageSize = pageSize;
    }

    @Override
    public Iterator<ChainRecord> iterator() {
        return new PageByPage();
    }

    private final class PageByPage implements Iterator<ChainRecord> {

        private Iterator<ChainRecord> page = Collections.emptyIterator();
        private long lastPosition;
        private boolean lastPageRead;

        @Override
        public boolean hasNext() {
            if (!page.hasNext() && !lastPageRead) {
                readNextPage();
            }
            return page.hasNext();
        }

        @Override
        public ChainRecord next() {
            if (!hasNext()) {
                throw new NoSuchElementException("The chain has no more records");
            }
            return page.next();
        }

        private void readNextPage() {
            ChainRows.ChainPage next = ChainRows.pageAfter(sql, lastPosition, pageSize);
            page = next.records().iterator();
            lastPosition = next.lastPosition();
            lastPageRead = next.records().size() < pageSize;
        }
    }
}
