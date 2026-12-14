package dev.kaantopcu.kasa.core.ledger;

interface PostingRule {

    void check(Posting posting);
}
