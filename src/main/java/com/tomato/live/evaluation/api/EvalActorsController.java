package com.tomato.live.evaluation.api;

import com.tomato.live.evaluation.application.EvalActorProvisioningService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/eval")
@Tag(name = "Evaluation")
@ConditionalOnProperty(prefix = "app.evaluation", name = "enabled", havingValue = "true")
public class EvalActorsController {

    private final EvalActorProvisioningService provisioningService;

    public EvalActorsController(EvalActorProvisioningService provisioningService) {
        this.provisioningService = provisioningService;
    }

    @PostMapping("/actors")
    @Operation(summary = "Provision persisted evaluation actors",
            description = "Available only when EVALUATION_ENABLED=true. Creates real user/rider-profile rows, JWTs, and nearby rider GEO positions.")
    public EvalActorsResponse createActors(@Valid @RequestBody EvalActorsRequest request) {
        return provisioningService.provision(request);
    }
}