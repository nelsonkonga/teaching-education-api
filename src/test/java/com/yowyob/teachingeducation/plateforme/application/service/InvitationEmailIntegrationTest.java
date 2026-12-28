package com.yowyob.teachingeducation.plateforme.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.yowyob.teachingeducation.kernel.KernelAppel;
import com.yowyob.teachingeducation.kernel.KernelClientProperties;
import com.yowyob.teachingeducation.plateforme.application.port.in.EnvoyerInvitationEmailUseCase;
import com.yowyob.teachingeducation.plateforme.application.port.in.EnvoyerInvitationEmailUseCase.EnvoyerInvitationEmailCommande;
import com.yowyob.teachingeducation.plateforme.application.port.out.EnvoiNotificationsPort;
import com.yowyob.teachingeducation.plateforme.application.port.out.MetadonneesFichier;
import com.yowyob.teachingeducation.plateforme.application.port.out.StockageFichiersPort;
import com.yowyob.teachingeducation.plateforme.domain.EtatEnvoi;
import com.yowyob.teachingeducation.plateforme.domain.ModeleNotification;
import com.yowyob.teachingeducation.plateforme.domain.TicketTempsReel;
import com.yowyob.teachingeducation.shared.autorisation.application.port.in.GererAutorisationsUseCase;
import com.yowyob.teachingeducation.shared.autorisation.domain.RoleCampus;
import com.yowyob.teachingeducation.shared.autorisation.domain.RolePlateforme;
import com.yowyob.teachingeducation.shared.securite.SecuriteConfiguration;
import com.yowyob.teachingeducation.shared.securite.SecuriteProperties;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/**
 * Tests d'intégration CU08 : envoi d'e-mail d'invitation vers recipientAddress (base réelle).
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "yowyob.kernel.tenant-id=" + InvitationEmailIntegrationTest.TENANT,
    "teaching.securite.verifier-tenant=true",
    "spring.task.scheduling.enabled=false"
})
class InvitationEmailIntegrationTest {

    static final String TENANT = "tenant-invitation-test";
    static final RSAKey CLE = genererCle();

    @Container
    @SuppressWarnings("rawtypes")
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void base(DynamicPropertyRegistry registre) {
        String hote = POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + POSTGRES.getDatabaseName();
        registre.add("spring.r2dbc.url", () -> "r2dbc:postgresql://" + hote);
        registre.add("spring.r2dbc.username", POSTGRES::getUsername);
        registre.add("spring.r2dbc.password", POSTGRES::getPassword);
        registre.add("spring.liquibase.url", POSTGRES::getJdbcUrl);
        registre.add("spring.liquibase.user", POSTGRES::getUsername);
        registre.add("spring.liquibase.password", POSTGRES::getPassword);
    }

    @TestConfiguration
    static class Doubles {
        @Bean
        @Primary
        ReactiveJwtDecoder decodeurDeTest(SecuriteProperties proprietes, KernelClientProperties kernel)
                throws JOSEException {
            NimbusReactiveJwtDecoder decodeur = NimbusReactiveJwtDecoder
                    .withPublicKey(CLE.toRSAPublicKey()).build();
            decodeur.setJwtValidator(SecuriteConfiguration.validateurs(proprietes, kernel.tenantId()));
            return decodeur;
        }

        @Bean
        @Primary
        StockageFichiersPort stockageFichiersDeTest() {
            return new StockageFichiersPort() {
                @Override
                public Mono<String> lienSigne(String kernelFileId, Duration duree, KernelAppel appel) {
                    return Mono.just("https://files.test/" + kernelFileId);
                }

                @Override
                public Mono<MetadonneesFichier> metadonnees(String kernelFileId, KernelAppel appel) {
                    return Mono.just(new MetadonneesFichier(kernelFileId, "admin-a", TENANT,
                            "application/pdf", 1024));
                }
            };
        }

        @Bean
        @Primary
        EnvoiNotificationsPort envoiNotificationsDeTest() {
            return new EnvoiNotificationsPort() {
                @Override
                public Mono<String> livrer(String destinataireId, ModeleNotification modele,
                        String titre, String corps, Map<String, String> variables, boolean email) {
                    return Mono.just("deliv-notif-" + UUID.randomUUID());
                }

                @Override
                public Mono<String> livrerParAdresse(String recipientAddress, ModeleNotification modele,
                        String titre, String corps, Map<String, String> variables) {
                    if (titre != null && titre.contains("ECHEC_INTEGRATION")) {
                        return Mono.error(new RuntimeException("kernel indisponible (test)"));
                    }
                    return Mono.just("deliv-addr-" + UUID.randomUUID());
                }

                @Override
                public Mono<TicketTempsReel> ticketTempsReel(KernelAppel appel, UUID institutionId) {
                    return Mono.just(new TicketTempsReel("wss://kernel.test/" + institutionId,
                            Instant.now().plusSeconds(60)));
                }
            };
        }
    }

    @Autowired
    EnvoyerInvitationEmailUseCase invitationService;

    @Autowired
    GererAutorisationsUseCase autorisations;

    UUID institutionId;

    @BeforeEach
    void preparer() {
        institutionId = UUID.randomUUID();
        autorisations.attribuer(institutionId, "admin-a", RoleCampus.ADMINISTRATEUR).block();
        autorisations.attribuerPlateforme("admin-p", RolePlateforme.ADMINISTRATEUR).block();
    }

    @Test
    void envoyerInvitationEmail_nominalPersisteLEnvoi() {
        EnvoyerInvitationEmailCommande cmd = new EnvoyerInvitationEmailCommande(
                "invite@exemple.test",
                institutionId,
                "admin-a",
                "Invitation au campus ISL",
                "Rejoignez notre campus.",
                Map.of("lienInvitation", "https://campus.test/invite/tok123",
                        "nomInstitution", "ISL"));

        StepVerifier.create(invitationService.envoyerInvitationEmail(cmd))
                .assertNext(inv -> {
                    assertThat(inv.id()).isNotNull();
                    assertThat(inv.recipientAddress()).isEqualTo("invite@exemple.test");
                    assertThat(inv.etat()).isEqualTo(EtatEnvoi.ENVOYEE);
                    assertThat(inv.kernelDeliveryId()).isNotBlank();
                    assertThat(inv.tentatives()).isEqualTo(1);
                    assertThat(inv.variables()).containsKey("lienInvitation");
                })
                .verifyComplete();
    }

    @Test
    void envoyerInvitationEmail_echecPersisteLEtatEnAttente() {
        EnvoyerInvitationEmailCommande cmd = new EnvoyerInvitationEmailCommande(
                "echec@exemple.test",
                institutionId,
                "admin-a",
                "ECHEC_INTEGRATION titre",
                "Corps",
                Map.of());

        StepVerifier.create(invitationService.envoyerInvitationEmail(cmd))
                .assertNext(inv -> {
                    assertThat(inv.etat()).isIn(EtatEnvoi.EN_ATTENTE, EtatEnvoi.ECHEC);
                    assertThat(inv.erreur()).isNotBlank();
                })
                .verifyComplete();
    }

    @Test
    void relancerInvitationsEnAttente_retourneLeNombreDeTentativesTraitees() {
        StepVerifier.create(invitationService.relancerInvitationsEnAttente())
                .assertNext(n -> assertThat(n).isGreaterThanOrEqualTo(0))
                .verifyComplete();
    }

    private static RSAKey genererCle() {
        try {
            return new RSAKeyGenerator(2048).keyID("cle-test-invitation").generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("unused")
    private static String jeton(String utilisateur) {
        try {
            Instant maintenant = Instant.now();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer("kernel-core")
                    .subject(utilisateur)
                    .issueTime(Date.from(maintenant))
                    .expirationTime(Date.from(maintenant.plusSeconds(600)))
                    .claim("tenantId", TENANT)
                    .claim("preferredUsername", utilisateur)
                    .claim("email", utilisateur + "@exemple.test")
                    .claim("permissions", List.of())
                    .build();
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(CLE.getKeyID()).build(), claims);
            jwt.sign(new RSASSASigner(CLE));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }
}
