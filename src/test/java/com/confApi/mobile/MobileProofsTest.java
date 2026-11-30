package com.confApi.mobile;

import org.springframework.mock.env.MockEnvironment;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.*;
import org.junit.jupiter.api.*;
import java.time.Instant;
import java.util.*;
import static com.confApi.mobile.MobilePersistenceFixture.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MobileProofsTest {
    MobilePersistenceFixture f;MobileProofs proofs;MobileSettings settings;
    final String uri="https://fixture.invalid/confApi4/mobile/perfil";
    @BeforeEach void setup() throws Exception {
        f=new MobilePersistenceFixture();settings=new MobileSettings(new MockEnvironment());proofs=new MobileProofs(f.repository,settings);
    }
    String proof(Map<String,Object> overrides,ECKey key) throws Exception {
        var claims=new JWTClaimsSet.Builder().issueTime(Date.from(Instant.now())).jwtID(UUID.randomUUID().toString())
            .claim("htm","GET").claim("htu",uri).claim("nonce",f.row().nonce()).claim("ath",MobileProofs.tokenHash(f.access));
        overrides.forEach(claims::claim);
        var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).type(new JOSEObjectType("dpop+jwt")).jwk(key.toPublicJWK()).build(),claims.build());
        jwt.sign(new ECDSASigner(key));return jwt.serialize();
    }
    @Test void publicKeyIsValidatedAndCanonicalized() throws Exception {
        var key=proofs.validatedKey(f.key.toPublicJWK().toJSONString());
        assertEquals(f.key.computeThumbprint().toString(),key.thumbprint());assertFalse(JWK.parse(key.publicJwk()).isPrivate());
        assertEquals(401,assertThrows(MobileFailure.class,()->proofs.validatedKey(f.key.toJSONString())).status);
        assertEquals(401,assertThrows(MobileFailure.class,()->proofs.validatedKey(new ECKeyGenerator(Curve.P_384).generate().toPublicJWK().toJSONString())).status);
        assertEquals(401,assertThrows(MobileFailure.class,()->proofs.validatedKey("{}" )).status);
    }
    @Test void validProofIsAcceptedOnceAcrossInstances() throws Exception {
        String proof=proof(Map.of(),f.key);proofs.verify(f.row(),f.access,proof,"GET",uri);
        assertEquals(1,f.count("autenticacao_controle"));
        assertEquals(401,assertThrows(MobileFailure.class,()->new MobileProofs(new MobileSessionRepository(f.source),settings).verify(f.row(),f.access,proof,"GET",uri)).status);
    }
    @Test void claimsMustBindMethodPathNonceTokenTimeAndUniqueId() throws Exception {
        for(Map<String,Object> invalid:List.<Map<String,Object>>of(Map.of("htm","POST"),Map.of("htu",uri+"/other"),Map.of("nonce",token("other-nonce")),
            Map.of("ath",hash(f.access)),Map.of("ath",MobileProofs.tokenHash("other-token")),Map.of("iat",Date.from(Instant.now().minusSeconds(130))),
            Map.of("iat",Date.from(Instant.now().plusSeconds(130))),Map.of("jti","short"))) {
            String bad=proof(invalid,f.key);assertEquals(401,assertThrows(MobileFailure.class,()->proofs.verify(f.row(),f.access,bad,"GET",uri)).status);
        }
        assertEquals(0,f.count("autenticacao_controle"));
    }
    @Test void acceptsClockSkewInBothDirectionsInsideTheNewWindow() throws Exception {
        for (long offset : new long[]{-115, 115}) {
            String signed = proof(Map.of("iat", Date.from(Instant.now().plusSeconds(offset))), f.key);
            assertDoesNotThrow(() -> proofs.verify(f.row(), f.access, signed, "GET", uri));
        }
        assertEquals(2, f.count("autenticacao_controle"));
    }

    @Test void allowsOneHourInEitherDirectionAfterTransition() throws Exception {
        Instant cutoff = MobileProofs.EXPANDED_WINDOW_FROM;
        assertEquals(120, MobileProofs.timeToleranceAt(cutoff.minusNanos(1)));
        assertEquals(3600, MobileProofs.timeToleranceAt(cutoff));

        Instant now = cutoff.plusSeconds(1).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        var expanded = new MobileProofs(f.repository, settings, java.time.Clock.fixed(now, java.time.ZoneOffset.UTC));
        for (long offset : new long[]{-3600, 3600}) {
            String signed = proof(Map.of("iat", Date.from(now.plusSeconds(offset))), f.key);
            assertDoesNotThrow(() -> expanded.verify(f.row(), f.access, signed, "GET", uri));
        }
        for (long offset : new long[]{-3601, 3601}) {
            String signed = proof(Map.of("iat", Date.from(now.plusSeconds(offset))), f.key);
            assertEquals("PROVA_INVALIDA",
                    assertThrows(MobileFailure.class, () -> expanded.verify(f.row(), f.access, signed, "GET", uri)).code);
        }
    }

    @Test void replayRecordSurvivesTheFullAcceptanceWindow() throws Exception {
        String signed = proof(Map.of("iat", Date.from(Instant.now().plusSeconds(115))), f.key);
        proofs.verify(f.row(), f.access, signed, "GET", uri);

        f.repository.purgeExpired(Instant.now().plusSeconds(7200));
        assertEquals(1, f.count("autenticacao_controle"));
        assertEquals("PROVA_REUTILIZADA",
                assertThrows(MobileFailure.class, () -> proofs.verify(f.row(), f.access, signed, "GET", uri)).code);

        f.repository.purgeExpired(Instant.now().plusSeconds(7261));
        assertEquals(0, f.count("autenticacao_controle"));
    }

    @Test void differentKeyAndModifiedSignatureAreRejected() throws Exception {
        String different=proof(Map.of(),new ECKeyGenerator(Curve.P_256).generate());
        assertEquals(401,assertThrows(MobileFailure.class,()->proofs.verify(f.row(),f.access,different,"GET",uri)).status);
        String valid=proof(Map.of(),f.key);String[] pieces=valid.split("\\.");String damaged=pieces[0]+"."+pieces[1]+"."+(pieces[2].charAt(0)=='A'?"B":"A")+pieces[2].substring(1);
        assertEquals(401,assertThrows(MobileFailure.class,()->proofs.verify(f.row(),f.access,damaged,"GET",uri)).status);
        assertEquals(0,f.count("autenticacao_controle"));
    }
    @Test void athUsesBase64UrlSha256AndStorageUsesHexHash() {
        assertEquals(43,MobileProofs.tokenHash(f.access).length());assertEquals(64,hash(f.access).length());assertNotEquals(MobileProofs.tokenHash(f.access),hash(f.access));
    }
    @Test void expectedPublicUriExcludesQuery() throws Exception {
        proofs.verify(f.row(),f.access,proof(Map.of(),f.key),"GET",uri+"?operation=test");
        assertEquals(1,f.count("autenticacao_controle"));
    }
    @Test void httpPrivateUriRequiresExplicitDevelopmentMode() throws Exception {
        String local="http://127.0.0.1:18088/mobile/perfil";String proof=proof(Map.of("htu",local),f.key);
        assertEquals(401,assertThrows(MobileFailure.class,()->proofs.verify(f.row(),f.access,proof,"GET",local)).status);
        var development=new MobileSettings(new MockEnvironment().withProperty("confianca.mobile.development", "true"));
        new MobileProofs(f.repository,development).verify(f.row(),f.access,proof,"GET",local);
    }
    @Test void replayStoreOutageIs503NotBadCredentials() throws Exception {
        var unavailable=mock(MobileSessionRepository.class);when(unavailable.recordProof(anyString(),any())).thenThrow(new MobileFailure(503,"PERSISTENCIA_INDISPONIVEL"));
        String proof=proof(Map.of(),f.key);
        assertEquals(503,assertThrows(MobileFailure.class,()->new MobileProofs(unavailable,settings).verify(f.row(),f.access,proof,"GET",uri)).status);
    }
    @Test void replayNamespaceDoesNotCollideWithV2KeyDerivation() throws Exception {
        String jti="fixture-replay-identifier";String proof=proof(Map.of("jti",jti),f.key);proofs.verify(f.row(),f.access,proof,"GET",uri);
        String stored=f.jdbc.queryForObject("SELECT key_hash FROM ConfiancaManger.autenticacao_controle WHERE kind='REPLAY'",String.class);
        assertEquals(hash("confapi:dpop:v1:"+f.key.computeThumbprint()+":"+jti),stored);
    }
}
