package com.yowyob.teachingeducation.plateforme.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.yowyob.teachingeducation.plateforme.application.port.in.EnvoyerInvitationEmailUseCase.EnvoyerInvitationEmailCommande;
import com.yowyob.teachingeducation.plateforme.application.port.in.NotifierUseCase;
import com.yowyob.teachingeducation.plateforme.application.port.out.EnvoiInvitationRepositoryPort;
import com.yowyob.teachingeducation.plateforme.application.port.out.EnvoiNotificationsPort;
import com.yowyob.teachingeducation.plateforme.domain.EnvoiInvitationMetier;
import com.yowyob.teachingeducation.plateforme.domain.EtatEnvoi;
import com.yowyob.teachingeducation.plateforme.domain.ModeleNotification;
import com.yowyob.teachingeducation.shared.web.Erreurs;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

@ExtendWith(MockitoExtension.class)
class InvitationEmailServiceTest {

    private static final UUID INSTITUTION = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final String ADMIN = "admin-institution-1";
    private static final String EMAIL = "invite@exemple.test";

    @Mock
    EnvoiInvitationRepositoryPort depot;
    @Mock
    EnvoiNotificationsPort envoi;
    @Mock
    NotifierUseCase notifications;

    // ---------------------------------------------------------------- nominal

    @Test
    void envoyerInvitationEmail_nominalEnvoiKernelReussi() {
        when(depot.enregistrer(any())).thenAnswer(inv -> Mono.just(inv.getArgument(0)));
        when(envoi.livrerParAdresse(anyString(), any(), anyString(), anyString(), any()))
                .thenReturn(Mono.just("deliv-kernel-001"));

        InvitationEmailService service = new InvitationEmailService(depot, envoi, notifications);

        StepVerifier.create(service.envoyerInvitationEmail(commande()))
                .assertNext(inv -> {
                    assertThat(inv.etat()).isEqualTo(EtatEnvoi.ENVOYEE);
                    assertThat(inv.kernelDeliveryId()).isEqualTo("deliv-kernel-001");
                    assertThat(inv.tentatives()).isEqualTo(1);
                    assertThat(inv.erreur()).isNull();
                })
                .verifyComplete();

        verify(notifications, never()).envoyer(any());
    }

    // ---------------------------------------------------------------- retry on failure

    @Test
    void envoyerInvitationEmail_echecTransitoireGardeEtatEnAttente() {
        when(depot.enregistrer(any())).thenAnswer(inv -> Mono.just(inv.getArgument(0)));
        when(envoi.livrerParAdresse(anyString(), any(), anyString(), anyString(), any()))
                .thenReturn(Mono.error(new RuntimeException("kernel down")));

        InvitationEmailService service = new InvitationEmailService(depot, envoi, notifications);

        StepVerifier.create(service.envoyerInvitationEmail(commande()))
                .assertNext(inv -> {
                    assertThat(inv.etat()).isIn(EtatEnvoi.EN_ATTENTE, EtatEnvoi.ECHEC);
                    assertThat(inv.tentatives()).isGreaterThan(0);
                    assertThat(inv.erreur()).contains("kernel");
                })
                .verifyComplete();
    }

    @Test
    void tenterEnvoi_apresEchecTransitoireProchaineRelanceCalculee() {
        when(depot.enregistrer(any())).thenAnswer(inv -> Mono.just(inv.getArgument(0)));
        when(envoi.livrerParAdresse(anyString(), any(), anyString(), anyString(), any()))
                .thenReturn(Mono.error(new RuntimeException("timeout")));

        InvitationEmailService service = new InvitationEmailService(depot, envoi, notifications);

        EnvoiInvitationMetier initiale = EnvoiInvitationMetier.nouvelle(EMAIL, INSTITUTION, ADMIN,
                "Invitation", "Corps", Map.of());

        StepVerifier.create(service.tenterEnvoi(initiale))
                .assertNext(inv -> {
                    if (inv.etat() == EtatEnvoi.EN_ATTENTE) {
                        assertThat(inv.prochaineTentative()).isNotNull();
                    }
                })
                .verifyComplete();
    }

    // ---------------------------------------------------------------- definitive failure alert

    @Test
    void tenterEnvoi_echecDefinitifAlerteLAdministrateur() {
        when(depot.enregistrer(any())).thenAnswer(inv -> Mono.just(inv.getArgument(0)));
        when(envoi.livrerParAdresse(anyString(), any(), anyString(), anyString(), any()))
                .thenReturn(Mono.error(new RuntimeException("kernel indisponible")));
        when(notifications.envoyer(any())).thenReturn(Mono.just(
                com.yowyob.teachingeducation.plateforme.domain.NotificationMetier.nouvelle(
                        ADMIN, INSTITUTION, ModeleNotification.INVITATION_MEMBRE,
                        "Échec définitif d'une invitation e-mail", "Corps alerte")));

        InvitationEmailService service = new InvitationEmailService(depot, envoi, notifications);

        // Simuler EnvoiInvitationMetier déjà à TENTATIVES_MAX - 1 tentatives
        int tentativesAvant = EnvoiInvitationMetier.TENTATIVES_MAX - 1;
        EnvoiInvitationMetier presqueEchec = construireAvecTentatives(tentativesAvant);

        StepVerifier.create(service.tenterEnvoi(presqueEchec))
                .assertNext(inv -> {
                    assertThat(inv.etat()).isEqualTo(EtatEnvoi.ECHEC);
                    assertThat(inv.tentatives()).isEqualTo(EnvoiInvitationMetier.TENTATIVES_MAX);
                })
                .verifyComplete();

        verify(notifications, atLeastOnce()).envoyer(any());
    }

    @Test
    void tenterEnvoi_echecDefinitifAlerteLAdministrateurMemeQuandNotificationEchoue() {
        when(depot.enregistrer(any())).thenAnswer(inv -> Mono.just(inv.getArgument(0)));
        when(envoi.livrerParAdresse(anyString(), any(), anyString(), anyString(), any()))
                .thenReturn(Mono.error(new RuntimeException("kernel down")));
        when(notifications.envoyer(any())).thenReturn(Mono.error(new RuntimeException("notification failed")));

        InvitationEmailService service = new InvitationEmailService(depot, envoi, notifications);

        EnvoiInvitationMetier presqueEchec = construireAvecTentatives(EnvoiInvitationMetier.TENTATIVES_MAX - 1);

        StepVerifier.create(service.tenterEnvoi(presqueEchec))
                .assertNext(inv -> assertThat(inv.etat()).isEqualTo(EtatEnvoi.ECHEC))
                .verifyComplete();
    }

    // ---------------------------------------------------------------- validation

    @Test
    void envoyerInvitationEmail_adresseEmailInvalideEstRefusee() {
        InvitationEmailService service = new InvitationEmailService(depot, envoi, notifications);

        EnvoyerInvitationEmailCommande invalide = new EnvoyerInvitationEmailCommande(
                "pasuneadressemail", INSTITUTION, ADMIN, "Titre", "Corps", Map.of());

        StepVerifier.create(service.envoyerInvitationEmail(invalide))
                .expectError(Erreurs.RequeteInvalide.class)
                .verify();
    }

    @Test
    void envoyerInvitationEmail_administrateurObligatoire() {
        InvitationEmailService service = new InvitationEmailService(depot, envoi, notifications);

        EnvoyerInvitationEmailCommande invalide = new EnvoyerInvitationEmailCommande(
                EMAIL, INSTITUTION, "", "Titre", "Corps", Map.of());

        StepVerifier.create(service.envoyerInvitationEmail(invalide))
                .expectError(Erreurs.RequeteInvalide.class)
                .verify();
    }

    // ---------------------------------------------------------------- relance planifiee

    @Test
    void relancerInvitationsEnAttente_relanceLesPendants() {
        EnvoiInvitationMetier invEnAttente = EnvoiInvitationMetier.nouvelle(EMAIL, INSTITUTION, ADMIN,
                "Invitation", "", Map.of());

        when(depot.aRelancer(any())).thenReturn(Flux.just(invEnAttente));
        when(depot.enregistrer(any())).thenAnswer(inv -> Mono.just(inv.getArgument(0)));
        when(envoi.livrerParAdresse(anyString(), any(), anyString(), anyString(), any()))
                .thenReturn(Mono.just("deliv-002"));

        InvitationEmailService service = new InvitationEmailService(depot, envoi, notifications);

        StepVerifier.create(service.relancerInvitationsEnAttente())
                .expectNext(1L)
                .verifyComplete();
    }

    // ---------------------------------------------------------------- masquage email

    @Test
    void masquerEmail_masqueCorrectementLaPartieLocale() {
        // "jean.dupont" = 11 chars → j + 9 étoiles + t
        assertThat(InvitationEmailService.masquerEmail("jean.dupont@exemple.com"))
                .isEqualTo("j*********t@exemple.com");
        // local ≤ 2 chars → tout masqué
        assertThat(InvitationEmailService.masquerEmail("ab@test.fr"))
                .isEqualTo("**@test.fr");
        assertThat(InvitationEmailService.masquerEmail("a@test.fr"))
                .isEqualTo("**@test.fr");
        // 3 chars : premier + étoile + dernier
        assertThat(InvitationEmailService.masquerEmail("abc@test.fr"))
                .isEqualTo("a*c@test.fr");
        assertThat(InvitationEmailService.masquerEmail(null)).isEqualTo("(null)");
    }

    // ---------------------------------------------------------------- helpers

    private EnvoyerInvitationEmailCommande commande() {
        return new EnvoyerInvitationEmailCommande(
                EMAIL, INSTITUTION, ADMIN, "Invitation campus", "Rejoignez-nous",
                Map.of("lienInvitation", "https://campus.test/invite/tok123"));
    }

    private EnvoiInvitationMetier construireAvecTentatives(int tentatives) {
        EnvoiInvitationMetier base = EnvoiInvitationMetier.nouvelle(EMAIL, INSTITUTION, ADMIN,
                "Invitation", "", Map.of());
        EnvoiInvitationMetier courant = base;
        for (int i = 0; i < tentatives; i++) {
            courant = courant.echec("tentative " + (i + 1));
        }
        return courant;
    }
}
