package com.yowyob.teachingeducation.plateforme.application.service;

import com.yowyob.teachingeducation.plateforme.application.port.in.EnvoyerInvitationEmailUseCase;
import com.yowyob.teachingeducation.plateforme.application.port.in.NotifierUseCase;
import com.yowyob.teachingeducation.plateforme.application.port.in.NotifierUseCase.EnvoyerNotificationCommande;
import com.yowyob.teachingeducation.plateforme.application.port.out.EnvoiInvitationRepositoryPort;
import com.yowyob.teachingeducation.plateforme.application.port.out.EnvoiNotificationsPort;
import com.yowyob.teachingeducation.plateforme.domain.EnvoiInvitationMetier;
import com.yowyob.teachingeducation.plateforme.domain.ModeleNotification;
import com.yowyob.teachingeducation.shared.web.Erreurs;
import java.time.Instant;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Implémentation M9 du port d'entrée {@link EnvoyerInvitationEmailUseCase}.
 *
 * <p>Flux nominal :</p>
 * <ol>
 *   <li>Valide la commande et crée un {@link EnvoiInvitationMetier} en état {@code EN_ATTENTE}.</li>
 *   <li>Persiste l'enregistrement avant d'appeler le Kernel.</li>
 *   <li>Appelle {@code EnvoiNotificationsPort.livrerParAdresse} (canal {@code EMAIL}).</li>
 *   <li>Sur succès : met à jour l'état en {@code ENVOYEE}.</li>
 *   <li>Sur échec transitoire : met à jour l'état en {@code EN_ATTENTE} avec backoff
 *       exponentiel ; le planificateur relancera.</li>
 *   <li>Sur échec définitif (tentatives ≥ {@value EnvoiInvitationMetier#TENTATIVES_MAX}) :
 *       passe en {@code ECHEC} et envoie une notification in-app à l'administrateur
 *       ({@code administrateurId}) — exception 2a du CU08.</li>
 * </ol>
 */
@Service
public class InvitationEmailService implements EnvoyerInvitationEmailUseCase {

    private static final Logger JOURNAL = LoggerFactory.getLogger(InvitationEmailService.class);

    private final EnvoiInvitationRepositoryPort depot;
    private final EnvoiNotificationsPort envoi;
    private final NotifierUseCase notifications;

    public InvitationEmailService(EnvoiInvitationRepositoryPort depot,
            EnvoiNotificationsPort envoi, NotifierUseCase notifications) {
        this.depot = depot;
        this.envoi = envoi;
        this.notifications = notifications;
    }

    @Override
    public Mono<EnvoiInvitationMetier> envoyerInvitationEmail(EnvoyerInvitationEmailCommande commande) {
        EnvoiInvitationMetier nouvel;
        try {
            nouvel = EnvoiInvitationMetier.nouvelle(
                    commande.recipientAddress(),
                    commande.institutionId(),
                    commande.administrateurId(),
                    commande.titre(),
                    commande.corps(),
                    commande.variables());
        } catch (IllegalArgumentException e) {
            return Mono.error(new Erreurs.RequeteInvalide("INVITATION_INVALIDE", e.getMessage()));
        }
        return depot.enregistrer(nouvel).flatMap(this::tenterEnvoi);
    }

    @Override
    public Mono<Long> relancerInvitationsEnAttente() {
        return depot.aRelancer(Instant.now())
                .concatMap(this::tenterEnvoi)
                .count();
    }

    Mono<EnvoiInvitationMetier> tenterEnvoi(EnvoiInvitationMetier inv) {
        return envoi.livrerParAdresse(inv.recipientAddress(), ModeleNotification.INVITATION_MEMBRE,
                        inv.titre(), inv.corps(), inv.variables())
                .flatMap(deliveryId -> depot.enregistrer(inv.envoyee(deliveryId)))
                .onErrorResume(e -> {
                    JOURNAL.warn("Échec d'envoi invitation {} vers {} : {}",
                            inv.id(), masquerEmail(inv.recipientAddress()), e.toString());
                    EnvoiInvitationMetier apresEchec = inv.echec(e.getMessage());
                    return depot.enregistrer(apresEchec)
                            .flatMap(sauvegarde -> {
                                if (sauvegarde.echecDefinitif()) {
                                    return alerterAdministrateur(sauvegarde).thenReturn(sauvegarde);
                                }
                                return Mono.just(sauvegarde);
                            });
                });
    }

    private Mono<Void> alerterAdministrateur(EnvoiInvitationMetier inv) {
        JOURNAL.error("Échec définitif de l'envoi invitation {} vers {} — alerte administrateur {}.",
                inv.id(), masquerEmail(inv.recipientAddress()), inv.administrateurId());
        String corps = "L'e-mail d'invitation vers " + masquerEmail(inv.recipientAddress())
                + " (institution " + inv.institutionId() + ") a définitivement échoué après "
                + inv.tentatives() + " tentatives. Veuillez renvoyer l'invitation manuellement.";
        EnvoyerNotificationCommande alerte = new EnvoyerNotificationCommande(
                inv.administrateurId(),
                inv.institutionId(),
                ModeleNotification.INVITATION_MEMBRE,
                "Échec définitif d'une invitation e-mail",
                corps,
                Map.of("invitationId", inv.id().toString(),
                        "recipientMasque", masquerEmail(inv.recipientAddress())));
        return notifications.envoyer(alerte)
                .doOnError(e -> JOURNAL.warn(
                        "Impossible d'alerter l'administrateur {} pour l'invitation {} : {}",
                        inv.administrateurId(), inv.id(), e.toString()))
                .onErrorComplete()
                .then();
    }

    /** Masque la partie locale de l'adresse pour ne pas journaliser de données sensibles. */
    static String masquerEmail(String adresse) {
        if (adresse == null) {
            return "(null)";
        }
        int at = adresse.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        String local = adresse.substring(0, at);
        String domaine = adresse.substring(at);
        if (local.length() <= 2) {
            return "**" + domaine;
        }
        return local.charAt(0) + "*".repeat(local.length() - 2) + local.charAt(local.length() - 1) + domaine;
    }
}
