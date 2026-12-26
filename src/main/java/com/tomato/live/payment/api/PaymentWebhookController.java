package com.tomato.live.payment.api;

import com.tomato.live.payment.application.PaymentWebhookService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/payments")
@Tag(name = "Payments")
public class PaymentWebhookController {

    private final PaymentWebhookService paymentWebhookService;

    public PaymentWebhookController(PaymentWebhookService paymentWebhookService) {
        this.paymentWebhookService = paymentWebhookService;
    }

    @PostMapping(value = "/webhook", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Receive a signed payment-provider event", description =
            "Verifies X-Signature as t=<unix seconds>,v1=<hex HMAC-SHA256> over <t>.<raw request body>. "
                    + "This endpoint is authenticated by the signature rather than a customer JWT.",
            parameters = @Parameter(name = "X-Signature", in = ParameterIn.HEADER, required = true,
                    schema = @Schema(type = "string", example = "t=1735200000,v1=<64-hex-character-signature>")),
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(schema = @Schema(implementation = PaymentWebhookRequest.class),
                            examples = @io.swagger.v3.oas.annotations.media.ExampleObject(value =
                                    "{\"id\":\"payment-event-id\",\"type\":\"payment.succeeded\","
                                            + "\"data\":{\"order_id\":\"00000000-0000-0000-0000-000000000001\","
                                            + "\"amount\":500}}"))))
    public PaymentWebhookResponse receiveWebhook(
            @RequestHeader(value = "X-Signature", required = false) String signature,
            @RequestBody byte[] rawBody) {
        return paymentWebhookService.process(signature, rawBody);
    }
}