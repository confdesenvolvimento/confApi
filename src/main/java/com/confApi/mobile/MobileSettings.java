package com.confApi.mobile;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import java.net.URI;
import java.util.*;

/** Configuração do gateway mobile carregada pelo Spring no servidor. */
@Component
public class MobileSettings {
    private final Environment properties;

    public MobileSettings(Environment properties) {
        this.properties = properties;
    }

    boolean enabled() {
        return properties.getProperty("confianca.mobile.enabled", Boolean.class, false);
    }

    boolean development() {
        return properties.getProperty("confianca.mobile.development", Boolean.class, false);
    }

    String secret(String key) {
        String value = properties.getProperty("confianca.mobile." + key, "");
        if (value.isBlank()) throw new MobileFailure(503, "CONFIGURACAO_INDISPONIVEL");
        return value;
    }

    String alertaTarifaDelegacaoSecret() {
        String secret = properties.getProperty("ALERTA_TARIFA_MOBILE_DELEGACAO_SECRET", "");
        if (secret.isBlank() || secret.length() < 32) throw new MobileFailure(503, "CONFIGURACAO_INDISPONIVEL");
        return secret;
    }

    String initial(String service) {
        return validate(properties.getProperty("confianca.mobile.services." + service, ""));
    }

    String emailSendUrl() {
        String value = properties.getProperty("confianca.mobile.email-send-url", "");
        if (value.isBlank()) throw new MobileFailure(503, "CONFIGURACAO_INDISPONIVEL");
        validate(value);
        return value;
    }

    String productionDestination(String service) {
        String value = properties.getProperty("confianca.mobile.production-services." + service, "");
        if(value.isBlank())return null;
        if(!allowedProductionOrigin(value))throw new MobileFailure(503,"DESTINO_NAO_AUTORIZADO");
        return validate(value);
    }
    String validate(String value) {
        try {
            URI uri=URI.create(value);
            if(uri.getHost()==null||uri.getUserInfo()!=null||uri.getQuery()!=null||uri.getFragment()!=null)throw new IllegalArgumentException();
            boolean local=development()&&"http".equals(uri.getScheme())&&local(uri.getHost());
            if(!local&&!"https".equals(uri.getScheme()))throw new IllegalArgumentException();
            return value.replaceAll("/+$","")+"/";
        } catch(Exception failure) { throw new MobileFailure(503,"DESTINO_INDISPONIVEL"); }
    }
    boolean allowedProductionOrigin(String value) {
        String origin=URI.create(validate(value)).getAuthority();
        String hosts = properties.getProperty("confianca.mobile.allowed-production-hosts", "");
        for (String allowed : hosts.split(",")) {
            if (allowed.trim().equalsIgnoreCase(origin)) return true;
        }
        return false;
    }
    static boolean local(String host) {
        if(host==null)return false;
        if(Set.of("localhost","::1","[::1]","0:0:0:0:0:0:0:1").contains(host))return true;
        if(!host.matches("\\d{1,3}(?:\\.\\d{1,3}){3}"))return false;
        int[] n=Arrays.stream(host.split("\\.")).mapToInt(Integer::parseInt).toArray();
        return Arrays.stream(n).allMatch(x->x<=255)&&(n[0]==127||n[0]==10||n[0]==192&&n[1]==168||n[0]==172&&n[1]>=16&&n[1]<=31);
    }
}
