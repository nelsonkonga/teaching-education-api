package com.yowyob.teachingeducation.plateforme.application.port.out;

import com.yowyob.teachingeducation.kernel.KernelAppel;
import com.yowyob.teachingeducation.plateforme.domain.ModeleNotification;
import com.yowyob.teachingeducation.plateforme.domain.TicketTempsReel;
import java.util.Map;
import java.util.UUID;
import reactor.core.publisher.Mono;

public interface EnvoiNotificationsPort {

    Mono<String> livrer(String destinataireId, ModeleNotification modele, String titre, String corps,
            Map<String, String> variables, boolean email);

    /**
     * Envoie un e-mail d'invitation à une adresse brute ({@code recipientAddress}) pour une
     * personne qui n'a pas encore de compte Yowyob.
     *
     * <p>Payload Kernel : {@code POST /api/notifications/deliveries} avec
     * {@code "channel":"EMAIL"} et {@code "recipientAddress"} à la place de
     * {@code "recipientUserId"}.</p>
     *
     * @param recipientAddress adresse e-mail brute du destinataire
     * @param modele           modèle de notification (ex. {@code INVITATION_MEMBRE})
     * @param titre            sujet de l'e-mail ({@code subject})
     * @param corps            corps de l'e-mail ({@code body}, obligatoire côté Kernel)
     * @param variables        variables de personnalisation passées au moteur de template
     * @return l'identifiant de livraison Kernel ({@code deliveryId})
     */
    Mono<String> livrerParAdresse(String recipientAddress, ModeleNotification modele,
            String titre, String corps, Map<String, String> variables);

    Mono<TicketTempsReel> ticketTempsReel(KernelAppel appel, UUID institutionId);
}
