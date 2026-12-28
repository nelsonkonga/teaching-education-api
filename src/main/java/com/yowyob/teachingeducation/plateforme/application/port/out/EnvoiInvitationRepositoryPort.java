package com.yowyob.teachingeducation.plateforme.application.port.out;

import com.yowyob.teachingeducation.plateforme.domain.EnvoiInvitationMetier;
import java.time.Instant;
import java.util.UUID;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Persistance des tentatives d'envoi d'e-mails d'invitation (CU08). */
public interface EnvoiInvitationRepositoryPort {

    Mono<EnvoiInvitationMetier> enregistrer(EnvoiInvitationMetier envoi);

    Mono<EnvoiInvitationMetier> trouver(UUID id);

    /** Retourne les envois {@code EN_ATTENTE} dont l'heure de prochaine tentative est atteinte. */
    Flux<EnvoiInvitationMetier> aRelancer(Instant maintenant);

    Flux<EnvoiInvitationMetier> echecs();

    Mono<Long> compterEchecs();
}
