package com.confApi.mobile;

final class MobileFailure extends RuntimeException {
    enum Integration { HUB, MANAGER }
    enum ProfileIssue { PERFIL_AUSENTE, FORMATO_INESPERADO, PERFIL_RECUSADO, IDENTIDADE_INVALIDA }
    enum CommunicationFailure { TEMPO_ESGOTADO, CONEXAO, INTERROMPIDA, ERRO_INTERNO }

    final int status;
    final String code;
    final int integrationStatus;
    Integration integration;
    CommunicationFailure integrationFailure;
    ProfileIssue profileIssue;

    MobileFailure(int status, String code) {
        this(status, code, 0);
    }

    MobileFailure(int status, String code, int integrationStatus) {
        super(code);
        this.status = status;
        this.code = code;
        this.integrationStatus = integrationStatus;
    }

    static MobileFailure invalidManagerProfile(ProfileIssue issue) {
        var failure = new MobileFailure(401, "ACESSO_INVALIDO");
        failure.integration = Integration.MANAGER;
        failure.profileIssue = issue;
        return failure;
    }

    MobileFailure fromIntegration(String service) {
        integration = switch (service) {
            case "hub" -> Integration.HUB;
            case "manager" -> Integration.MANAGER;
            default -> null;
        };
        return this;
    }

    MobileFailure withCommunicationFailure(CommunicationFailure reason) {
        integrationFailure = reason;
        return this;
    }
}
