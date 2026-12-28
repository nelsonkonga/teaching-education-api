package com.yowyob.teachingeducation.plateforme.adapter.out.kernel;

import static org.assertj.core.api.Assertions.assertThat;

import com.yowyob.teachingeducation.kernel.KernelAppel;
import com.yowyob.teachingeducation.kernel.NotificationKernelClient;
import com.yowyob.teachingeducation.plateforme.domain.ModeleNotification;
import com.yowyob.teachingeducation.plateforme.domain.TicketTempsReel;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class EnvoiNotificationsKernelTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String DESTINATAIRE = "dddddddd-dddd-dddd-dddd-dddddddddddd";
    private static final String DELIVERY_IN_APP = "eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee";
    private static final String DELIVERY_EMAIL = "ffffffff-ffff-ffff-ffff-ffffffffffff";

    @Test
    void livrerEnvoieUneRequeteParCanalAuFormatKernel() throws Exception {
        try (FauxKernelHttp kernel = new FauxKernelHttp(appel -> {
            JsonNode corps = JSON.readTree(appel.corps());
            String canal = corps.get("channel").asString();
            String id = "EMAIL".equals(canal) ? DELIVERY_EMAIL : DELIVERY_IN_APP;
            return FauxKernelHttp.enveloppe(livraison(id, canal));
        })) {
            EnvoiNotificationsKernel envoi = new EnvoiNotificationsKernel(
                    new NotificationKernelClient(kernel.webClient()));

            StepVerifier.create(envoi.livrer(DESTINATAIRE, ModeleNotification.INVITATION_MEMBRE, "Invitation",
                            "Rejoignez le campus", Map.of("campus", "ISL"), true))
                    .expectNext(DELIVERY_IN_APP)
                    .verifyComplete();

            assertThat(kernel.appels()).hasSize(2);
            assertThat(kernel.appels()).extracting(FauxKernelHttp.Appel::chemin)
                    .containsOnly("/api/notifications/deliveries");
            assertThat(kernel.appels()).extracting(a -> JSON.readTree(a.corps()).get("channel").asString())
                    .containsExactly("IN_APP", "EMAIL");
            JsonNode premier = JSON.readTree(kernel.appels().getFirst().corps());
            assertThat(premier.get("recipientUserId").asString()).isEqualTo(DESTINATAIRE);
            assertThat(premier.get("body").asString()).isEqualTo("Rejoignez le campus");
            assertThat(premier.get("subject").asString()).isEqualTo("Invitation");
            assertThat(premier.get("templateCode").asString()).isEqualTo("INVITATION_MEMBRE");
            assertThat(premier.has("channels")).isFalse();
            assertThat(premier.has("template")).isFalse();
            assertThat(premier.has("title")).isFalse();
        }
    }

    @Test
    void livrerSansEmailNEnvoieQueInApp() throws Exception {
        try (FauxKernelHttp kernel = new FauxKernelHttp(appel -> FauxKernelHttp.enveloppe(
                livraison(DELIVERY_IN_APP, "IN_APP")))) {
            EnvoiNotificationsKernel envoi = new EnvoiNotificationsKernel(
                    new NotificationKernelClient(kernel.webClient()));

            StepVerifier.create(envoi.livrer(DESTINATAIRE, ModeleNotification.NOTE_PUBLIEE, "Note publiée",
                            "", Map.of(), false))
                    .expectNext(DELIVERY_IN_APP)
                    .verifyComplete();

            assertThat(kernel.appels()).singleElement().satisfies(appel -> {
                JsonNode corps = JSON.readTree(appel.corps());
                assertThat(corps.get("channel").asString()).isEqualTo("IN_APP");
                assertThat(corps.get("body").asString()).isEqualTo("Note publiée");
            });
        }
    }

    @Test
    void ticketTempsReelEnvoieLesCanauxEtLitWebSocketUrl() throws Exception {
        UUID institution = UUID.fromString("11111111-1111-1111-1111-111111111111");
        String expire = "2026-12-28T12:15:00Z";
        try (FauxKernelHttp kernel = new FauxKernelHttp(appel -> FauxKernelHttp.enveloppe("""
                {"webSocketUrl":"wss://kernel-core-dev.yowyob.com/ws/realtime?ticket=abc",\
                "ticketExpiresAt":"%s","connectionExpiresAt":"2026-12-28T13:00:00Z",\
                "channels":["%s"]}
                """.formatted(expire, institution)))) {
            EnvoiNotificationsKernel envoi = new EnvoiNotificationsKernel(
                    new NotificationKernelClient(kernel.webClient()));

            StepVerifier.create(envoi.ticketTempsReel(KernelAppel.utilisateur("jwt", "org-1"), institution))
                    .expectNext(new TicketTempsReel(
                            "wss://kernel-core-dev.yowyob.com/ws/realtime?ticket=abc", Instant.parse(expire)))
                    .verifyComplete();

            assertThat(kernel.appels()).singleElement().satisfies(appel -> {
                assertThat(appel.methode()).isEqualTo("POST");
                assertThat(appel.chemin()).isEqualTo("/api/realtime/tickets");
                JsonNode corps = JSON.readTree(appel.corps());
                assertThat(corps.get("channels").isArray()).isTrue();
                assertThat(corps.get("channels").get(0).asString()).isEqualTo(institution.toString());
                assertThat(corps.has("organizationId")).isFalse();
                assertThat(corps.has("institutionId")).isFalse();
            });
        }
    }

    // ---------------------------------------------------------------- livrerParAdresse

    @Test
    void livrerParAdresseEnvoieRecipientAddressEtCanalEmail() throws Exception {
        String adresse = "invite@exemple.test";
        String deliveryId = "cccccccc-cccc-cccc-cccc-cccccccccccc";
        try (FauxKernelHttp kernel = new FauxKernelHttp(appel ->
                FauxKernelHttp.enveloppe(livraisonParAdresse(deliveryId, adresse)))) {
            EnvoiNotificationsKernel envoi = new EnvoiNotificationsKernel(
                    new NotificationKernelClient(kernel.webClient()));

            StepVerifier.create(envoi.livrerParAdresse(adresse, ModeleNotification.INVITATION_MEMBRE,
                            "Invitation campus", "Rejoignez notre campus ISL",
                            Map.of("lienInvitation", "https://campus.test/invite/tok")))
                    .expectNext(deliveryId)
                    .verifyComplete();

            assertThat(kernel.appels()).singleElement().satisfies(appel -> {
                assertThat(appel.chemin()).isEqualTo("/api/notifications/deliveries");
                JsonNode corps = JSON.readTree(appel.corps());
                // recipientAddress à la place de recipientUserId
                assertThat(corps.get("recipientAddress").asString()).isEqualTo(adresse);
                assertThat(corps.has("recipientUserId")).isFalse();
                // canal fixé EMAIL
                assertThat(corps.get("channel").asString()).isEqualTo("EMAIL");
                assertThat(corps.get("subject").asString()).isEqualTo("Invitation campus");
                assertThat(corps.get("body").asString()).isEqualTo("Rejoignez notre campus ISL");
                assertThat(corps.get("templateCode").asString()).isEqualTo("INVITATION_MEMBRE");
                assertThat(corps.get("variables").get("lienInvitation").asString())
                        .isEqualTo("https://campus.test/invite/tok");
            });
        }
    }

    @Test
    void livrerParAdresse_corpsVideUtiliseLeTitre() throws Exception {
        String adresse = "invite2@exemple.test";
        String deliveryId = "dddddddd-0000-0000-0000-000000000001";
        try (FauxKernelHttp kernel = new FauxKernelHttp(appel ->
                FauxKernelHttp.enveloppe(livraisonParAdresse(deliveryId, adresse)))) {
            EnvoiNotificationsKernel envoi = new EnvoiNotificationsKernel(
                    new NotificationKernelClient(kernel.webClient()));

            StepVerifier.create(envoi.livrerParAdresse(adresse, ModeleNotification.INVITATION_MEMBRE,
                            "Invitation campus", null, Map.of()))
                    .expectNext(deliveryId)
                    .verifyComplete();

            assertThat(kernel.appels()).singleElement().satisfies(appel -> {
                JsonNode corps = JSON.readTree(appel.corps());
                assertThat(corps.get("body").asString()).isEqualTo("Invitation campus");
            });
        }
    }

    private static String livraison(String id, String canal) {
        return """
                {"id":"%s","recipientUserId":"%s","channel":"%s","templateCode":"INVITATION_MEMBRE",\
                "subject":"Invitation","body":"Rejoignez le campus","status":"QUEUED"}
                """.formatted(id, DESTINATAIRE, canal);
    }

    private static String livraisonParAdresse(String id, String adresse) {
        return """
                {"id":"%s","recipientAddress":"%s","channel":"EMAIL","templateCode":"INVITATION_MEMBRE",\
                "subject":"Invitation campus","body":"Rejoignez notre campus ISL","status":"QUEUED"}
                """.formatted(id, adresse);
    }
}
