package com.tomato.live.evaluation.api;

import java.util.List;

public record EvalActorsResponse(
        List<EvalActorToken> riders,
        List<EvalActorToken> restaurants,
        List<EvalActorToken> customers) {
}