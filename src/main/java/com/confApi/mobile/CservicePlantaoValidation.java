package com.confApi.mobile;

import com.confApi.authv2.V2;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class CservicePlantaoValidation {
    private final MobileUpstream upstream;

    CservicePlantaoValidation(MobileUpstream upstream) {
        this.upstream = upstream;
    }

    public boolean consume(String login, String key, String code) {
        var result = V2.request(upstream.destination("cservice"), "/api/token/plantao/validar",
                "POST", Map.of("login", login, "key", key, "code", code),
                V2.token("CSERVICE_PLANTAO_TOKEN"), null);
        var valid = result.path("valid");
        if (!valid.isBoolean()) throw new V2.Failure(503);
        return valid.booleanValue();
    }
}
