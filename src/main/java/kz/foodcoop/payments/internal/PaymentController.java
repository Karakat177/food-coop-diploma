package kz.foodcoop.payments.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.qrcode.QRCodeWriter;
import io.swagger.v3.oas.annotations.tags.Tag;
import kz.foodcoop.shared.ApiException;
import kz.foodcoop.shared.AppProperties;
import kz.foodcoop.shared.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

@Tag(name = "5. Payments (Kaspi QR sandbox)")
@RestController
@RequestMapping("/api/payments")
@RequiredArgsConstructor
class PaymentController {
    private final PaymentService service;
    private final PaymentRepository payments;
    private final KaspiSandbox sandbox;
    private final AppProperties props;
    private final ObjectMapper json;

    record WebhookBody(String eventId, String providerRef, BigDecimal amount) {}

    private Payment own(String providerRef) {
        return payments.findByProviderRef(providerRef).filter(p -> p.getPayerId() == CurrentUser.get().id())
                .orElseThrow(ApiException::notFound);
    }

    /** The QR code as a picture. */
    @PreAuthorize("hasRole('FAMILY')")
    @GetMapping(path = "/{providerRef}/qr.png", produces = MediaType.IMAGE_PNG_VALUE)
    byte[] qr(@PathVariable String providerRef) throws WriterException, IOException {
        var out = new ByteArrayOutputStream();
        MatrixToImageWriter.writeToStream(new QRCodeWriter().encode(own(providerRef).getQrPayload(), BarcodeFormat.QR_CODE, 400, 400), "png", out);
        return out.toByteArray();
    }

    /** Called by the payment system. The signature proves the sender; the body is read as text because it is signed as text. */
    @PostMapping(path = "/webhook", consumes = MediaType.APPLICATION_JSON_VALUE)
    Map<String, PaymentService.WebhookResult> webhook(@RequestHeader(name = "X-Signature", required = false) String signature,
                                                      @RequestBody String body) {
        if (!sandbox.validSignature(body, signature)) throw ApiException.unauthorized("SIGNATURE");
        WebhookBody event;
        try {
            event = json.readValue(body, WebhookBody.class);
        } catch (JsonProcessingException e) {
            throw ApiException.badRequest("VALIDATION");
        }
        if (event.eventId() == null || event.providerRef() == null || event.amount() == null) throw ApiException.badRequest("VALIDATION");
        return Map.of("result", service.confirm(event.eventId(), event.providerRef(), event.amount()));
    }

    /** Sandbox only: acts as the Kaspi app where the family presses "Pay", then sends the signed webhook. */
    @PreAuthorize("hasRole('FAMILY')")
    @PostMapping("/{providerRef}/sandbox-pay")
    Map<String, PaymentService.WebhookResult> pay(@PathVariable String providerRef) throws JsonProcessingException {
        if (!props.kaspi().sandbox()) throw ApiException.notFound();
        Payment p = own(providerRef);
        String body = json.writeValueAsString(new WebhookBody(UUID.randomUUID().toString(), providerRef, p.getAmount()));
        return webhook(sandbox.sign(body), body);
    }
}
