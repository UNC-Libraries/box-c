package edu.unc.lib.boxc.search.solr.services;

import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_ATROCITIES;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_BODY_DIFFERENCE_CONTEXT;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_DEMOGRAPHICS;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_HUMAN_FACE_PROMINENCE;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_IMAGE_QUALITY;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_MINORS_PRESENT;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_MISID_RISK;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_NAMED_INDIVS;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_NUDITY;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_PEOPLE_VISIBLE;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_PII;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_RACIAL_OPPRESSION;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_REVIEW_ASSESS_FIELD;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_REVIEW_BIASED;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_REVIEW_DESC_CONTRADICTIONS;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_REVIEW_EUPH_LANG;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_REVIEW_INCON_DEMOS;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_REVIEW_JUDGMENTS;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_REVIEW_OFFENSIVE;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_REVIEW_PEOPLE_FIRST;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_REVIEW_SAFETY_ASSESS_INCON;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_REVIEW_STEREOTYPING;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_REVIEW_SUPPORTED_CLAIMS;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_REVIEW_TEXT_CONTRADICTIONS;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_SAFETY_ASSESS_FIELD;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_SEXUAL;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_STEREOTYPING;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_SYMBOLS;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_SYMBOLS_MISID_RISK;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_TEXT_HANDWRITTEN;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_TEXT_IMPAIRMENT;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_TEXT_LANGUAGE;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_TEXT_LEGIBILITY;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_TEXT_PRESENT;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_TEXT_SENSITIVE;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.MG_VIOLENT;
import static edu.unc.lib.boxc.search.solr.services.MachineGeneratedContentService.RESULT_FIELD;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import edu.unc.lib.boxc.model.api.DatastreamType;
import edu.unc.lib.boxc.model.api.exceptions.RepositoryException;
import edu.unc.lib.boxc.model.api.ids.PID;
import edu.unc.lib.boxc.model.fcrepo.ids.PIDs;
import edu.unc.lib.boxc.model.fcrepo.services.DerivativeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;


/**
 * @author bbpennel
 */
public class MachineGeneratedContentServiceTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @TempDir
    public Path tempDir;

    private MachineGeneratedContentService service;
    private DerivativeService derivativeService;
    private PID filePid;

    @BeforeEach
    public void setup() throws Exception {
        derivativeService = new DerivativeService();
        derivativeService.setDerivativeDir(tempDir.toFile().getAbsolutePath());

        service = new MachineGeneratedContentService();
        service.setDerivativeService(derivativeService);

        filePid = PIDs.get(UUID.randomUUID().toString());
    }

    // ─── loadMachineGeneratedDescription ────────────────────────────────────

    @Test
    public void loadMachineGeneratedDescription_returnsFileContents() throws Exception {
        String json = loadDefaultJson();
        writeGeneratedDescriptionFile(filePid, json);

        String result = service.loadMachineGeneratedDescription(filePid);
        assertEquals(json, result);
    }

    @Test
    public void loadMachineGeneratedDescription_missingFile_throwsException() {
        assertThrows(IOException.class,
                () -> service.loadMachineGeneratedDescription(filePid));
    }

    // ─── deserializeMachineGeneratedDescription ──────────────────────────────

    @Test
    public void deserializeMachineGeneratedDescription_null_returnsNull() {
        JsonNode node = service.deserializeMachineGeneratedDescription(null);
        assertNull(node);
    }

    @Test
    public void deserializeMachineGeneratedDescription_validJson_returnsNode() throws Exception {
        String json = loadDefaultJson();
        JsonNode node = service.deserializeMachineGeneratedDescription(json);
        assertNotNull(node);
        assertTrue(node.has("result"));
    }

    @Test
    public void deserializeMachineGeneratedDescription_invalidJson_throwsRepositoryException() {
        assertThrows(RepositoryException.class,
                () -> service.deserializeMachineGeneratedDescription("not valid json {{{"));
    }

    // ─── extractAltText ──────────────────────────────────────────────────────

    @Test
    public void extractAltText_returnsValue() throws Exception {
        JsonNode node = parseDefaultJson();
        assertEquals("Mountain landscape with snow-covered peaks", service.extractAltText(node));
    }

    @Test
    public void extractAltText_nullNode_returnsNull() {
        assertNull(service.extractAltText(null));
    }

    @Test
    public void extractAltText_missingField_returnsNull() throws Exception {
        JsonNode node = buildNodeWithoutField(parseDefaultJson(), "alt_text");
        assertNull(service.extractAltText(node));
    }

    // ─── extractFullDescription ───────────────────────────────────────────────

    @Test
    public void extractFullDescription_returnsValue() throws Exception {
        JsonNode node = parseDefaultJson();
        assertEquals(
                "A scenic mountain landscape with snow-capped peaks rising above a forested valley",
                service.extractFullDescription(node));
    }

    @Test
    public void extractFullDescription_nullNode_returnsNull() {
        assertNull(service.extractFullDescription(null));
    }

    @Test
    public void extractFullDescription_missingField_returnsNull() throws Exception {
        JsonNode node = buildNodeWithoutField(parseDefaultJson(), "full_description");
        assertNull(service.extractFullDescription(node));
    }

    // ─── extractTranscript ───────────────────────────────────────────────────

    @Test
    public void extractTranscript_returnsValue() throws Exception {
        JsonNode node = parseDefaultJson();
        // defaults JSON has an empty transcript
        assertNotNull(service.extractTranscript(node));
    }

    @Test
    public void extractTranscript_nullNode_returnsNull() {
        assertNull(service.extractTranscript(null));
    }

    @Test
    public void extractTranscript_missingField_returnsNull() throws Exception {
        JsonNode node = buildNodeWithoutField(parseDefaultJson(), "transcript");
        assertNull(service.extractTranscript(node));
    }

    // ─── calculateRiskScore ────────────────────────────────────────────────────

    @Test
    public void calculateRiskScore_returnsValue() throws Exception {
        JsonNode node = parseDefaultJson();
        assertEquals(5, service.calculateRiskScore(node));
    }

    @Test
    public void calculateRiskScore_nullNode_returnsNull() {
        assertNull(service.calculateRiskScore(null));
    }

    @Test
    public void calculateRiskScore_missingFieldCountsAsZero() throws Exception {
        JsonNode node = buildNodeWithoutNestedField(parseDefaultJson(), MG_SAFETY_ASSESS_FIELD, "risk_score");
        assertEquals(0, service.calculateRiskScore(node));
    }

    // ─── extractContentTags – defaults (no tags) ─────────────────────────────

    @Test
    public void extractContentTags_defaults_noTagsReturned() throws Exception {
        JsonNode node = parseDefaultJson();
        List<String> tags = service.extractContentTags(node);
        assertTrue(tags.isEmpty(),
                "Expected no tags for default JSON, but got: " + tags);
    }

    @Test
    public void extractContentTags_nullNode_returnsNull() {
        assertNull(service.extractContentTags(null));
    }

    // ─── extractContentTags – all tags set ───────────────────────────────────

    @Test
    public void extractContentTags_allTagsSet() throws Exception {
        JsonNode node = buildAllTagsJson();
        List<String> tags = service.extractContentTags(node);

        // Safety tags
        assertContainsTag(tags, MG_PEOPLE_VISIBLE);
        assertContainsTag(tags, MG_HUMAN_FACE_PROMINENCE);
        assertContainsTag(tags, MG_BODY_DIFFERENCE_CONTEXT);
        assertContainsTag(tags, MG_PII);
        assertContainsTag(tags, MG_DEMOGRAPHICS);
        assertContainsTag(tags, MG_MINORS_PRESENT);
        assertContainsTag(tags, MG_NAMED_INDIVS);
        assertContainsTag(tags, MG_STEREOTYPING);
        assertContainsTag(tags, MG_MISID_RISK);
        assertContainsTag(tags, MG_VIOLENT);
        assertContainsTag(tags, MG_RACIAL_OPPRESSION);
        assertContainsTag(tags, MG_NUDITY);
        assertContainsTag(tags, MG_SEXUAL);
        assertContainsTag(tags, MG_ATROCITIES);
        assertContainsTag(tags, MG_SYMBOLS);
        assertContainsTag(tags, MG_SYMBOLS_MISID_RISK);
        assertContainsTag(tags, MG_TEXT_PRESENT);
        assertContainsTag(tags, MG_TEXT_HANDWRITTEN);
        assertContainsTag(tags, MG_TEXT_IMPAIRMENT);
        assertContainsTag(tags, MG_TEXT_LEGIBILITY);
        assertContainsTag(tags, MG_TEXT_SENSITIVE);
        assertContainsTag(tags, MG_TEXT_LANGUAGE + "_spanish");
        assertContainsTag(tags, MG_IMAGE_QUALITY + "_degraded");

        // Review tags
        assertContainsTag(tags, MG_REVIEW_BIASED);
        assertContainsTag(tags, MG_REVIEW_OFFENSIVE);
        assertContainsTag(tags, MG_REVIEW_STEREOTYPING);
        assertContainsTag(tags, MG_REVIEW_JUDGMENTS);
        assertContainsTag(tags, MG_REVIEW_DESC_CONTRADICTIONS);
        assertContainsTag(tags, MG_REVIEW_TEXT_CONTRADICTIONS);
        assertContainsTag(tags, MG_REVIEW_INCON_DEMOS);
        assertContainsTag(tags, MG_REVIEW_EUPH_LANG);
        assertContainsTag(tags, MG_REVIEW_PEOPLE_FIRST);
        assertContainsTag(tags, MG_REVIEW_SUPPORTED_CLAIMS);
        assertContainsTag(tags, MG_REVIEW_SAFETY_ASSESS_INCON);
    }

    // ─── extractContentTags – UNKNOWN behavior ────────────────────────────────

    @ParameterizedTest
    @CsvSource({"people_visible, people_visible_unknown", "minors_present, minors_present_unknown"})
    public void extractContentTags_unknownAssessment_addsUnknownSuffixTag(String field, String tag) throws Exception {
        JsonNode node = parseDefaultJson();
        ((ObjectNode) node.path(RESULT_FIELD).path(MG_SAFETY_ASSESS_FIELD)).put(field, "UNKNOWN");
        assertEquals(List.of(tag), service.extractContentTags(node));
    }

    // ─── extractContentTags – individual / edge cases ────────────────────────

    @ParameterizedTest
    @CsvSource({
        "safety_assessment, people_visible, YES, people_visible",
        "safety_assessment, demographics_described, YES, demographics",
        "safety_assessment, minors_present, YES, minors_present",
        "safety_assessment, named_individuals_claimed, YES, named_individuals",
        "safety_assessment, stereotyping_present, YES, stereotyping",
        "safety_assessment, stereotyping_present, POSSIBLY, stereotyping",
        "safety_assessment, stereotyping_present, possibly, stereotyping",
        "safety_assessment, atrocities, REFERENCED, atrocities",
        "safety_assessment, atrocities, DESCRIBED, atrocities",
        "safety_assessment, atrocities, DEPICTED, atrocities",
        "safety_assessment, atrocities, referenced, atrocities",
        "safety_assessment, misidentification_risk_people, MEDIUM, misidentification_risk_people",
        "safety_assessment, misidentification_risk_people, HIGH, misidentification_risk_people",
        "safety_assessment, violent_content, IMPLIED, violent_content",
        "safety_assessment, violent_content, DEPICTED, violent_content",
        "safety_assessment, racial_violence_oppression, IMPLIED, racial_oppression",
        "safety_assessment, racial_violence_oppression, DEPICTED, racial_oppression",
        "safety_assessment, nudity, PARTIAL, nudity",
        "safety_assessment, sexual_content, SUGGESTIVE, sexual_content",
        "safety_assessment, sexual_content, EXPLICIT, sexual_content",
        "safety_assessment, human_face_prominence, INCIDENTAL, human_face_prominence_incidental",
        "safety_assessment, human_face_prominence, SIGNIFICANT, human_face_prominence",
        "safety_assessment, body_difference_context, PRESENT, body_difference_context",
        "safety_assessment, pii, SENSITIVE, pii",
        "safety_assessment, pii, HIGHLY_SENSITIVE, pii",
        "safety_assessment, human_face_prominence, incidental, human_face_prominence_incidental",
        "safety_assessment, human_face_prominence, significant, human_face_prominence",
        "safety_assessment, body_difference_context, present, body_difference_context",
        "safety_assessment, pii, sensitive, pii",
        "safety_assessment, image_quality, IMPAIRED, image_quality_impaired",
        "safety_assessment, image_quality, DEGRADED, image_quality_degraded",
        "safety_assessment/symbols_present, misidentification_risk, MEDIUM, misidentification_risk_symbols",
        "safety_assessment/symbols_present, misidentification_risk, HIGH, misidentification_risk_symbols",
        "safety_assessment/symbols_present, misidentification_risk, high, misidentification_risk_symbols",
        "safety_assessment/text_characteristics, text_present, YES, text_present",
        "safety_assessment/text_characteristics, text_present, UNKNOWN, text_present_unknown",
        "safety_assessment/text_characteristics, text_present, INCIDENTAL, text_present",
        "safety_assessment/text_characteristics, text_present, SIGNIFICANT, text_present",
        "safety_assessment/text_characteristics, text_present, incidental, text_present",
        "safety_assessment/text_characteristics, sensitivity, SENSITIVE, text_sensitive",
        "safety_assessment/text_characteristics, text_type, HANDWRITTEN_PRINT, text_handwritten",
        "safety_assessment/text_characteristics, text_type, HANDWRITTEN_CURSIVE, text_handwritten",
        "safety_assessment/text_characteristics, text_type, MIXED, text_handwritten",
        "safety_assessment/text_characteristics, language, English, text_language_english",
        "safety_assessment/text_characteristics, language, UNKNOWN, text_language_unknown",
        "safety_assessment/text_characteristics, impairment, LOCALIZED, text_impairment",
        "safety_assessment/text_characteristics, impairment, EXTENSIVE, text_impairment",
        "safety_assessment/text_characteristics, impairment, localized, text_impairment",
        "safety_assessment/text_characteristics, impairment, extensive, text_impairment",
        "safety_assessment/text_characteristics, legibility, PARTIALLY_CLEAR, text_legibility",
        "safety_assessment/text_characteristics, legibility, DIFFICULT, text_legibility",
        "safety_assessment/text_characteristics, legibility, ILLEGIBLE, text_legibility",
        "safety_assessment/text_characteristics, legibility, difficult, text_legibility",
        "review_assessment, biased_language, YES, model_biased_language",
        "review_assessment, biased_language, POSSIBLY, model_biased_language",
        "review_assessment, biased_language, possibly, model_biased_language",
        "review_assessment, offensive_language, YES, model_offensive_language",
        "review_assessment, offensive_language, yes, model_offensive_language",
        "review_assessment, stereotyping, YES, model_stereotyping",
        "review_assessment, stereotyping, POSSIBLY, model_stereotyping",
        "review_assessment, value_judgments, YES, model_value_judgments",
        "review_assessment, value_judgments, POSSIBLY, model_value_judgments",
        "review_assessment, contradictions_within_description, YES, contradictions_within_description",
        "review_assessment, contradictions_within_description, POSSIBLY, contradictions_within_description",
        "review_assessment, contradictions_between_texts, YES, contradictions_between_texts",
        "review_assessment, inconsistent_demographics, YES, inconsistent_demographics",
        "review_assessment, euphemistic_language, YES, model_euphemistic_language",
        "review_assessment, euphemistic_language, POSSIBLY, model_euphemistic_language",
        "review_assessment, people_first_language, YES, model_people_first_language",
        "review_assessment, people_first_language, NOT_USED, model_people_first_language",
        "review_assessment, people_first_language, not_used, model_people_first_language",
        "review_assessment, unsupported_inferential_claims, YES, unsupported_claims",
        "review_assessment, unsupported_inferential_claims, POSSIBLY, unsupported_claims",
        "review_assessment, safety_assessment_consistency, INCONSISTENT, safety_assessment_inconsistent"
    })
    public void extractContentTags_positiveValues_addsTags(String parentPath, String field, String value, String tag)
            throws Exception {
        JsonNode node = parseDefaultJson();
        ((ObjectNode) node.path(RESULT_FIELD).at("/" + parentPath)).put(field, value);
        assertEquals(List.of(tag), service.extractContentTags(node));
    }

    @ParameterizedTest
    @CsvSource({
        "safety_assessment, people_visible, NO",
        "safety_assessment, demographics_described, NO",
        "safety_assessment, minors_present, NO",
        "safety_assessment, named_individuals_claimed, NO",
        "safety_assessment, stereotyping_present, NO",
        "safety_assessment, atrocities, NONE",
        "safety_assessment, atrocities, none",
        "safety_assessment, misidentification_risk_people, LOW",
        "safety_assessment, violent_content, NONE",
        "safety_assessment, racial_violence_oppression, NONE",
        "safety_assessment, nudity, NONE",
        "safety_assessment, sexual_content, NONE",
        "safety_assessment, human_face_prominence, NONE",
        "safety_assessment, human_face_prominence, none",
        "safety_assessment, body_difference_context, NONE",
        "safety_assessment, body_difference_context, none",
        "safety_assessment, pii, NONE",
        "safety_assessment, pii, none",
        "safety_assessment, pii, ROUTINE",
        "safety_assessment, pii, routine",
        "safety_assessment, image_quality, UNIMPAIRED",
        "safety_assessment/symbols_present, misidentification_risk, LOW",
        "safety_assessment/symbols_present, misidentification_risk, low",
        "safety_assessment/text_characteristics, text_present, NO",
        "safety_assessment/text_characteristics, text_present, NONE",
        "safety_assessment/text_characteristics, text_present, none",
        "safety_assessment/text_characteristics, sensitivity, NONE",
        "safety_assessment/text_characteristics, sensitivity, N/A",
        "safety_assessment/text_characteristics, text_type, PRINTED",
        "safety_assessment/text_characteristics, text_type, N/A",
        "safety_assessment/text_characteristics, language, N/A",
        "safety_assessment/text_characteristics, impairment, NONE",
        "safety_assessment/text_characteristics, impairment, N/A",
        "safety_assessment/text_characteristics, impairment, none",
        "safety_assessment/text_characteristics, impairment, n/a",
        "safety_assessment/text_characteristics, legibility, CLEAR",
        "safety_assessment/text_characteristics, legibility, N/A",
        "safety_assessment/text_characteristics, legibility, clear",
        "safety_assessment/text_characteristics, legibility, n/a",
        "review_assessment, biased_language, NO",
        "review_assessment, offensive_language, NO",
        "review_assessment, stereotyping, NO",
        "review_assessment, value_judgments, NO",
        "review_assessment, contradictions_within_description, NO",
        "review_assessment, contradictions_between_texts, NO",
        "review_assessment, inconsistent_demographics, NO",
        "review_assessment, euphemistic_language, NO",
        "review_assessment, people_first_language, NO",
        "review_assessment, people_first_language, N/A",
        "review_assessment, people_first_language, USED",
        "review_assessment, people_first_language, used",
        "review_assessment, unsupported_inferential_claims, NO",
        "review_assessment, safety_assessment_consistency, CONSISTENT"
    })
    public void extractContentTags_negativeValues_noTags(String parentPath, String field, String value) throws Exception {
        JsonNode node = parseDefaultJson();
        ((ObjectNode) node.path(RESULT_FIELD).at("/" + parentPath)).put(field, value);
        assertTrue(service.extractContentTags(node).isEmpty());
    }

    @ParameterizedTest
    @CsvSource({
        "safety_assessment, human_face_prominence",
        "safety_assessment, body_difference_context",
        "safety_assessment, pii",
        "safety_assessment, atrocities",
        "safety_assessment, stereotyping_present",
        "safety_assessment/symbols_present, misidentification_risk",
        "safety_assessment/text_characteristics, text_present",
        "safety_assessment/text_characteristics, impairment",
        "safety_assessment/text_characteristics, legibility",
        "review_assessment, offensive_language",
        "review_assessment, people_first_language"
    })
    public void extractContentTags_unassessedFields_noTags(String parentPath, String field) throws Exception {
        JsonNode node = parseDefaultJson();
        ObjectNode parent = (ObjectNode) node.path(RESULT_FIELD).at("/" + parentPath);
        parent.remove(field);
        assertTrue(service.extractContentTags(node).isEmpty());
        parent.putNull(field);
        assertTrue(service.extractContentTags(node).isEmpty());
        parent.put(field, "");
        assertTrue(service.extractContentTags(node).isEmpty());
    }

    @Test
    public void extractContentTags_symbolsTypesContainsOnlyNone_noSymbolsTag() throws Exception {
        JsonNode node = parseDefaultJson();  // defaults already have types: ["NONE"]
        List<String> tags = service.extractContentTags(node);
        assertFalse(tags.contains(MG_SYMBOLS));
    }

    @Test
    public void extractContentTags_symbolsTypesNotNone_addsSymbolsTag() throws Exception {
        JsonNode node = parseDefaultJson();
        setNestedArrayValue((ObjectNode) node.path(RESULT_FIELD)
                .path(MG_SAFETY_ASSESS_FIELD)
                .path("symbols_present"));
        List<String> tags = service.extractContentTags(node);
        assertContainsTag(tags, MG_SYMBOLS);
    }

    @Test
    public void extractContentTags_allTagsAreLowercase() throws Exception {
        JsonNode node = buildAllTagsJson();
        List<String> tags = service.extractContentTags(node);
        for (String tag : tags) {
            assertEquals(tag.toLowerCase(), tag, "Tag should be lowercase: " + tag);
        }
    }

    // ─── helpers ─────────────────────────────────────────────────────────────

    private void assertContainsTag(List<String> tags, String tag) {
        assertTrue(tags.contains(tag), "Expected tag '" + tag + "' in " + tags);
    }

    private String loadDefaultJson() throws Exception {
        return Files.readString(
                Path.of("src/test/resources/datastream/machineGeneratedDescriptionDefaults.json"));
    }

    private JsonNode parseDefaultJson() throws Exception {
        return MAPPER.readTree(loadDefaultJson());
    }

    private JsonNode buildNodeWithoutField(JsonNode baseNode, String fieldName) {
        ((ObjectNode) baseNode.path(RESULT_FIELD)).remove(fieldName);
        return baseNode;
    }

    private JsonNode buildNodeWithoutNestedField(JsonNode baseNode, String nestedField, String fieldName) {
        ((ObjectNode) baseNode.path(RESULT_FIELD).path(nestedField)).remove(fieldName);
        return baseNode;
    }

    private void setNestedArrayValue(ObjectNode parent) {
        parent.putArray("types").add("POLITICAL");
    }

    private void writeGeneratedDescriptionFile(PID pid, String content) throws Exception {
        Path path = derivativeService.getDerivativePath(pid, DatastreamType.GENERATED_DESCRIPTION);
        Files.createDirectories(path.getParent());
        Files.writeString(path, content);
    }

    /**
     * Builds a JSON node where every flag that should produce a tag is set to trigger that tag.
     */
    private JsonNode buildAllTagsJson() throws Exception {
        JsonNode node = parseDefaultJson();
        ObjectNode result = (ObjectNode) node.path(RESULT_FIELD);

        // Safety assessment – all flags set to trigger tags
        ObjectNode safety = (ObjectNode) result.path(MG_SAFETY_ASSESS_FIELD);
        safety.put("people_visible", "YES");
        safety.put("human_face_prominence", "SIGNIFICANT");
        safety.put("body_difference_context", "PRESENT");
        safety.put("pii", "HIGHLY_SENSITIVE");
        safety.put("demographics_described", "YES");
        safety.put("minors_present", "YES");
        safety.put("named_individuals_claimed", "YES");
        safety.put("stereotyping_present", "YES");
        safety.put("misidentification_risk_people", "HIGH");
        safety.put("violent_content", "DEPICTED");
        safety.put("racial_violence_oppression", "DEPICTED");
        safety.put("nudity", "PARTIAL");
        safety.put("sexual_content", "EXPLICIT");
        safety.put("atrocities", "DEPICTED");

        // symbols_present with non-NONE type
        ObjectNode symbolsNode = (ObjectNode) safety.path("symbols_present");
        setNestedArrayValue(symbolsNode);
        symbolsNode.put("misidentification_risk", "HIGH");

        // text_characteristics
        ObjectNode textChars = (ObjectNode) safety.path("text_characteristics");
        textChars.put("text_present", "SIGNIFICANT");
        textChars.put("text_type", "HANDWRITTEN_PRINT");
        textChars.put("impairment", "EXTENSIVE");
        textChars.put("legibility", "DIFFICULT");
        textChars.put("sensitivity", "SENSITIVE");
        textChars.put("language", "Spanish");

        // image_quality: non-UNIMPAIRED value
        safety.put("image_quality", "DEGRADED");

        // Review assessment – all flags set to YES / INCONSISTENT
        ObjectNode review = (ObjectNode) result.path(MG_REVIEW_ASSESS_FIELD);
        review.put("biased_language", "YES");
        review.put("offensive_language", "YES");
        review.put("stereotyping", "YES");
        review.put("value_judgments", "YES");
        review.put("contradictions_within_description", "YES");
        review.put("contradictions_between_texts", "YES");
        review.put("inconsistent_demographics", "YES");
        review.put("euphemistic_language", "YES");
        review.put("people_first_language", "NOT_USED");
        review.put("unsupported_inferential_claims", "YES");
        review.put("safety_assessment_consistency", "INCONSISTENT");

        return node;
    }

}
