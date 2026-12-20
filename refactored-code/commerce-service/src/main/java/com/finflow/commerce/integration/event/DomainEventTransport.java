package com.finflow.commerce.integration.event;

/**
 * Delivers one serialized envelope. Implementations must block until the broker acknowledges
 * (or throw), so the relay only marks a row PUBLISHED after a confirmed send.
 */
public interface DomainEventTransport {

    void send(DomainEventOutbox row) throws Exception;
}
