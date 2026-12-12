package spring.study.chat.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.UUID;

public record BoardShareRequest(@NotNull UUID id, @NotBlank String roomId, @NotNull @Positive Long boardId) {}
