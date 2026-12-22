package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.ledger.ChainRecord;
import dev.kaantopcu.kasa.core.ledger.UnreadableRecordException;

import java.util.Collections;
import java.util.Iterator;
import java.util.NoSuchElementException;

final class ChainPages implements Iterable<ChainRecord> {

    private static final int ONE_RECORD = 1;

    private final Sql sql;
    private final int pageSize;

    ChainPages(Sql sql, int pageSize) {
        this.sql = sql;
        this.pageSize = pageSize;
    }

    @Override
    public Iterator<ChainRecord> iterator() {
        return new PageByPage(pageSize);
    }

    private final class PageByPage implements Iterator<ChainRecord> {

        private Iterator<ChainRecord> page = Collections.emptyIterator();
        private int size;
        private long lastPosition;
        private boolean lastPageRead;

        private PageByPage(int size) {
            this.size = size;
        }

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
            ChainRows.ChainPage next = nextPage();
            page = next.records().iterator();
            lastPosition = next.lastPosition();
            lastPageRead = next.records().size() < size;
        }

        // One unreadable record fails its whole page, so the page is read again one by one to find which it is.
        private ChainRows.ChainPage nextPage() {
            try {
                return ChainRows.pageAfter(sql, lastPosition, size);
            } catch (PostgresStoreException databaseFailure) {
                throw databaseFailure;
            } catch (RuntimeException unreadable) {
                if (size == ONE_RECORD) {
                    throw new UnreadableRecordException(lastPosition + 1, unreadable);
                }
                size = ONE_RECORD;
                return nextPage();
            }
        }
    }
}
