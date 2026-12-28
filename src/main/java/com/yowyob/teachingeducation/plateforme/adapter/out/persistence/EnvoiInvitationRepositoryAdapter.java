package com.yowyob.teachingeducation.plateforme.adapter.out.persistence;

import static org.springframework.data.relational.core.query.Criteria.where;
import static org.springframework.data.relational.core.query.Query.query;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yowyob.teachingeducation.plateforme.application.port.out.EnvoiInvitationRepositoryPort;
import com.yowyob.teachingeducation.plateforme.domain.EnvoiInvitationMetier;
import com.yowyob.teachingeducation.plateforme.domain.EtatEnvoi;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Repository
class EnvoiInvitationRepositoryAdapter implements EnvoiInvitationRepositoryPort {

    private static final TypeReference<Map<String, String>> TYPE_MAP = new TypeReference<>() {};
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final R2dbcEntityTemplate template;

    EnvoiInvitationRepositoryAdapter(R2dbcEntityTemplate template) {
        this.template = template;
    }

    @Override
    public Mono<EnvoiInvitationMetier> enregistrer(EnvoiInvitationMetier envoi) {
        return template.selectOne(query(where("id").is(envoi.id())), EnvoiInvitationEntity.class)
                .flatMap(existant -> template.update(versEntite(envoi)))
                .switchIfEmpty(template.insert(versEntite(envoi)))
                .map(e -> versDomaine(e));
    }

    @Override
    public Mono<EnvoiInvitationMetier> trouver(UUID id) {
        return template.selectOne(query(where("id").is(id)), EnvoiInvitationEntity.class)
                .map(e -> versDomaine(e));
    }

    @Override
    public Flux<EnvoiInvitationMetier> aRelancer(Instant maintenant) {
        return template.select(EnvoiInvitationEntity.class)
                .matching(query(where("etat").is(EtatEnvoi.EN_ATTENTE.name())
                        .and(where("prochaine_tentative").isNull()
                                .or("prochaine_tentative").lessThanOrEquals(maintenant)))
                        .sort(Sort.by(Sort.Order.asc("prochaine_tentative")))
                        .limit(50))
                .all()
                .map(e -> versDomaine(e));
    }

    @Override
    public Flux<EnvoiInvitationMetier> echecs() {
        return template.select(EnvoiInvitationEntity.class)
                .matching(query(where("etat").is(EtatEnvoi.ECHEC.name()))
                        .sort(Sort.by(Sort.Order.desc("cree_le"))))
                .all()
                .map(e -> versDomaine(e));
    }

    @Override
    public Mono<Long> compterEchecs() {
        return template.count(query(where("etat").is(EtatEnvoi.ECHEC.name())), EnvoiInvitationEntity.class);
    }

    private static EnvoiInvitationEntity versEntite(EnvoiInvitationMetier m) {
        String variablesJson;
        try {
            variablesJson = MAPPER.writeValueAsString(m.variables() == null ? Map.of() : m.variables());
        } catch (Exception e) {
            variablesJson = "{}";
        }
        return new EnvoiInvitationEntity(m.id(), m.recipientAddress(), m.institutionId(), m.administrateurId(),
                m.titre(), m.corps(), variablesJson, m.kernelDeliveryId(), m.etat().name(),
                m.tentatives(), m.prochaineTentative(), m.erreur(), m.creeLe());
    }

    private static EnvoiInvitationMetier versDomaine(EnvoiInvitationEntity e) {
        Map<String, String> variables;
        try {
            variables = e.variablesJson() == null || e.variablesJson().isBlank()
                    ? Map.of()
                    : MAPPER.readValue(e.variablesJson(), TYPE_MAP);
        } catch (Exception ex) {
            variables = Map.of();
        }
        EtatEnvoi etat = e.etat() == null ? EtatEnvoi.EN_ATTENTE : EtatEnvoi.valueOf(e.etat());
        return new EnvoiInvitationMetier(e.id(), e.recipientAddress(), e.institutionId(),
                e.administrateurId(), e.titre(), e.corps(), variables, e.kernelDeliveryId(),
                etat, e.tentatives(), e.prochaineTentative(), e.erreur(), e.creeLe());
    }
}
