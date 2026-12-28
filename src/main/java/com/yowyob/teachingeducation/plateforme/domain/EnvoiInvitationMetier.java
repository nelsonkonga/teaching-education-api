package com.yowyob.teachingeducation.plateforme.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Tentative d'envoi d'un e-mail d'invitation à une adresse brute ({@code recipientAddress}).
 * Utilisée pour CU08 : comptes campus par invitation — le destinataire n'a pas encore de compte Yowyob.
 *
 * <p>M3 (Arron) appelle {@code EnvoyerInvitationEmailUseCase} ; M9 persiste cet enregistrement
 * pour relancer automatiquement en cas d'échec transitoire et alerter l'administrateur sur un
 * échec définitif (exception 2a du CU08).</p>
 */
public record EnvoiInvitationMetier(
        UUID id,
        String recipientAddress,
        UUID institutionId,
        String administrateurId,
        String titre,
        String corps,
        Map<String, String> variables,
        String kernelDeliveryId,
        EtatEnvoi etat,
        int tentatives,
        Instant prochaineTentative,
        String erreur,
        Instant creeLe) {

    public static final int TITRE_MAX = 180;
    public static final int CORPS_MAX = 4000;
    public static final int TENTATIVES_MAX = 5;

    private static final Pattern REGEX_EMAIL =
            Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    public EnvoiInvitationMetier {
        if (id == null || institutionId == null || creeLe == null || etat == null) {
            throw new IllegalArgumentException("id, institutionId, etat et creeLe sont obligatoires.");
        }
        if (recipientAddress == null || recipientAddress.isBlank()
                || !REGEX_EMAIL.matcher(recipientAddress).matches()) {
            throw new IllegalArgumentException("recipientAddress doit être une adresse e-mail valide.");
        }
        if (administrateurId == null || administrateurId.isBlank()) {
            throw new IllegalArgumentException("administrateurId est obligatoire pour alerter en cas d'échec.");
        }
        if (titre == null || titre.isBlank() || titre.length() > TITRE_MAX) {
            throw new IllegalArgumentException(
                    "Le titre est obligatoire et fait au plus " + TITRE_MAX + " caractères.");
        }
        if (corps == null || corps.length() > CORPS_MAX) {
            throw new IllegalArgumentException("Le corps fait au plus " + CORPS_MAX + " caractères.");
        }
    }

    public static EnvoiInvitationMetier nouvelle(
            String recipientAddress,
            UUID institutionId,
            String administrateurId,
            String titre,
            String corps,
            Map<String, String> variables) {
        Instant maintenant = Instant.now();
        return new EnvoiInvitationMetier(
                UUID.randomUUID(),
                recipientAddress,
                institutionId,
                administrateurId,
                titre.trim(),
                corps == null ? "" : corps.trim(),
                variables == null ? Map.of() : Map.copyOf(variables),
                null,
                EtatEnvoi.EN_ATTENTE,
                0,
                maintenant.plus(Duration.ofMinutes(1)),
                null,
                maintenant);
    }

    public EnvoiInvitationMetier envoyee(String deliveryId) {
        return new EnvoiInvitationMetier(id, recipientAddress, institutionId, administrateurId,
                titre, corps, variables, deliveryId, EtatEnvoi.ENVOYEE,
                tentatives + 1, null, null, creeLe);
    }

    public EnvoiInvitationMetier echec(String message) {
        int n = tentatives + 1;
        EtatEnvoi nouvelEtat = n >= TENTATIVES_MAX ? EtatEnvoi.ECHEC : EtatEnvoi.EN_ATTENTE;
        Instant prochaine = nouvelEtat == EtatEnvoi.ECHEC ? null
                : Instant.now().plus(Duration.ofSeconds((long) Math.pow(2, n) * 30));
        return new EnvoiInvitationMetier(id, recipientAddress, institutionId, administrateurId,
                titre, corps, variables, kernelDeliveryId, nouvelEtat,
                n, prochaine, message, creeLe);
    }

    public boolean aRelancer(Instant maintenant) {
        return etat == EtatEnvoi.EN_ATTENTE
                && (prochaineTentative == null || !prochaineTentative.isAfter(maintenant));
    }

    /** Vrai si l'envoi a définitivement échoué (max tentatives atteint). */
    public boolean echecDefinitif() {
        return etat == EtatEnvoi.ECHEC;
    }
}
