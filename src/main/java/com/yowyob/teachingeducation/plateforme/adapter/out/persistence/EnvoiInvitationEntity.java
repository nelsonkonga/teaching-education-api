package com.yowyob.teachingeducation.plateforme.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

@Table("plateforme_envoi_invitation")
record EnvoiInvitationEntity(
        @Id UUID id,
        String recipientAddress,
        UUID institutionId,
        String administrateurId,
        String titre,
        String corps,
        /** Variables sérialisées en JSON (ex. {"lienInvitation":"https://..."}). */
        String variablesJson,
        String kernelDeliveryId,
        String etat,
        int tentatives,
        Instant prochaineTentative,
        String erreur,
        Instant creeLe) {
}
