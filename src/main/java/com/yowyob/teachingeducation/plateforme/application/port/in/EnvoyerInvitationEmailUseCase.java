package com.yowyob.teachingeducation.plateforme.application.port.in;

import com.yowyob.teachingeducation.plateforme.domain.EnvoiInvitationMetier;
import java.util.Map;
import java.util.UUID;
import reactor.core.publisher.Mono;

/**
 * Port d'entrée M9 — invitation par e-mail (CU08 : comptes campus par invitation).
 *
 * <p>M3 (institutions) appelle ce port pour envoyer ou renvoyer un e-mail d'invitation à une
 * adresse brute ({@code recipientAddress}) d'une personne qui n'a pas encore de compte Yowyob.
 * M9 persiste la tentative, réessaie en cas d'échec transitoire et alerte l'administrateur
 * qui a initié l'invitation si l'envoi échoue définitivement (exception 2a du CU08).</p>
 *
 * <h2>Contrat pour M3</h2>
 * <ul>
 *   <li>Appelez {@link #envoyerInvitationEmail} en passant l'adresse e-mail du destinataire,
 *       l'identifiant de l'institution, l'identifiant de l'administrateur ayant lancé
 *       l'invitation et les variables de personnalisation (p. ex. {@code lienInvitation},
 *       {@code nomInstitution}, {@code roleCible}).</li>
 *   <li>Le {@link EnvoiInvitationMetier} retourné est à l'état {@code EN_ATTENTE} ou
 *       {@code ENVOYEE} selon que le premier appel Kernel a réussi ou non.</li>
 *   <li>M9 relance automatiquement les tentatives en attente toutes les 30 secondes.
 *       Après {@value EnvoiInvitationMetier#TENTATIVES_MAX} tentatives infructueuses,
 *       l'état passe à {@code ECHEC} et une notification in-app est envoyée à
 *       l'administrateur ({@code administrateurId}).</li>
 *   <li>Ne transmettez jamais de jeton d'invitation brut dans {@code corps} ; utilisez
 *       {@code variables} pour les données sensibles (ex. {@code lienInvitation}) et laissez
 *       le modèle Kernel les insérer côté rendu.</li>
 * </ul>
 */
public interface EnvoyerInvitationEmailUseCase {

    /**
     * Déclenche l'envoi d'un e-mail d'invitation vers {@code recipientAddress}.
     *
     * @param commande les paramètres de l'invitation
     * @return l'enregistrement créé, avec son état initial
     */
    Mono<EnvoiInvitationMetier> envoyerInvitationEmail(EnvoyerInvitationEmailCommande commande);

    /**
     * Relance les envois en attente dont l'heure de prochaine tentative est atteinte.
     * Appelé périodiquement par le planificateur M9 ; M3 n'a pas à l'appeler.
     *
     * @return le nombre de tentatives traitées
     */
    Mono<Long> relancerInvitationsEnAttente();

    /**
     * Paramètres de l'invitation.
     *
     * @param recipientAddress adresse e-mail brute du destinataire (obligatoire, format valide)
     * @param institutionId    identifiant de l'institution qui invite (obligatoire)
     * @param administrateurId identifiant Yowyob de l'administrateur qui initie l'invitation ;
     *                         reçoit une notification en cas d'échec définitif (obligatoire)
     * @param titre            sujet de l'e-mail (obligatoire, ≤ {@value EnvoiInvitationMetier#TITRE_MAX} car.)
     * @param corps            corps texte de l'e-mail (peut être vide, ≤ {@value EnvoiInvitationMetier#CORPS_MAX} car.)
     * @param variables        variables de personnalisation passées au moteur de template Kernel ;
     *                         ne pas inclure de secrets bruts (jetons, mots de passe)
     */
    record EnvoyerInvitationEmailCommande(
            String recipientAddress,
            UUID institutionId,
            String administrateurId,
            String titre,
            String corps,
            Map<String, String> variables) {
    }
}
