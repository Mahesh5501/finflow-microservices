package com.finflow.credit.card.dto;

import com.finflow.credit.card.domain.BlockType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record BlockCardRequest(@NotNull BlockType type, @Size(max = 255) String reason) {
}
