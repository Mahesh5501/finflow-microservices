package com.finflow.credit.card.domain;

/** TEMPORARY can be lifted by the customer; LOST/STOLEN are permanent and trigger a replacement card. */
public enum BlockType {
    TEMPORARY,
    LOST,
    STOLEN;

    public boolean permanent() {
        return this != TEMPORARY;
    }
}
