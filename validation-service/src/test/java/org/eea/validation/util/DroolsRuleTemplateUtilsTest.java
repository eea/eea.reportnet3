package org.eea.validation.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.bson.types.ObjectId;
import org.drools.template.ObjectDataCompiler;
import org.eea.interfaces.vo.dataset.enums.EntityTypeEnum;
import org.eea.interfaces.vo.dataset.enums.ErrorTypeEnum;
import org.eea.interfaces.vo.dataset.schemas.rule.enums.AutomaticRuleTypeEnum;
import org.eea.validation.persistence.schemas.rule.Rule;
import org.eea.validation.service.RuleExpressionService;
import org.eea.validation.service.impl.RuleExpressionServiceImpl;
import org.eea.validation.util.drools.compose.ConditionsDrools;
import org.eea.validation.util.drools.compose.SchemasDrools;
import org.eea.validation.util.drools.compose.TypeValidation;
import org.junit.Before;
import org.junit.Test;
import org.kie.api.builder.Message;
import org.kie.api.io.ResourceType;
import org.kie.internal.utils.KieHelper;

/**
 * Tests for {@link DroolsRuleTemplateUtils} (VG-036). They use the real rule expression parser
 * and the real templateRules.drl.
 */
public class DroolsRuleTemplateUtilsTest {

  private static final String OID = "5f0c8d8e1a2b3c4d5e6f7a8b";
  private static final String OID2 = "60a1b2c3d4e5f6a7b8c9d0e1";
  private static final String SQL_CONDITION = "isSQLSentenceWithCode(this.datasetId.id, '" + OID
      + "', this.records.size > 0 && this.records.get(0) != null && this.records.get(0).dataProviderCode != null ? this.records.get(0).dataProviderCode : 'XX')";

  private RuleExpressionService ruleExpressionService;

  @Before
  public void setUp() throws Exception {
    Constructor<RuleExpressionServiceImpl> constructor =
        RuleExpressionServiceImpl.class.getDeclaredConstructor();
    constructor.setAccessible(true);
    ruleExpressionService = constructor.newInstance();
  }

  /** The conditions written by the server-side rule generators. */
  private List<String> serverGeneratedConditions() {
    String ref = new ObjectId().toString();
    EntityTypeEnum field = EntityTypeEnum.FIELD;
    AutomaticRuleTypeEnum type = AutomaticRuleTypeEnum.FIELD_TYPE;
    ErrorTypeEnum error = ErrorTypeEnum.ERROR;
    List<Rule> rules = new ArrayList<>();
    rules.add(AutomaticRules.createRequiredRule(ref, field, "n", "s", type, "d", error));
    rules.add(AutomaticRules.createRequiredRulePoint(ref, field, "n", "s", type, "d", error));
    rules.add(AutomaticRules.createNumberIntegerAutomaticRule(ref, field, "n", "s", type, "d", error));
    rules.add(AutomaticRules.createNumberDecimalAutomaticRule(ref, field, "n", "s", type, "d", error));
    rules.add(AutomaticRules.createDateAutomaticRule(ref, field, "n", "s", type, "d", error));
    rules.add(AutomaticRules.createDateTimeAutomaticRule(ref, field, "n", "s", type, "d", error));
    rules.add(AutomaticRules.createBooleanAutomaticRule(ref, field, "n", "s", type, "d", error));
    rules.add(AutomaticRules.createLatAutomaticRule(ref, field, "n", "s", type, "d"));
    rules.add(AutomaticRules.createLongAutomaticRule(ref, field, "n", "s", type, "d"));
    rules.add(AutomaticRules.createUrlAutomaticRule(ref, field, "n", "s", type, "d", error));
    rules.add(AutomaticRules.createPhoneAutomaticRule(ref, field, "n", "s", type, "d", error));
    rules.add(AutomaticRules.createEmailAutomaticRule(ref, field, "n", "s", type, "d", error));
    rules.addAll(AutomaticRules.createCodelistAutomaticRule(ref, field, "n",
        Arrays.asList("AT", "Item with spaces & (brackets)", "[x]"), "s", type, "d", error));
    rules.addAll(AutomaticRules.createMultiSelectCodelistAutomaticRule(ref, field, "n",
        Arrays.asList("A", "B"), "s", type, "d", error));
    rules.add(AutomaticRules.createFKAutomaticRule(ref, field, "n", "s",
        AutomaticRuleTypeEnum.FIELD_LINK, "d", new ObjectId().toString(), true, error));
    rules.add(AutomaticRules.createUniqueConstraintAutomaticRule(ref, EntityTypeEnum.TABLE, "n",
        "s", AutomaticRuleTypeEnum.TABLE_UNIQUENESS, "d", "m", new ObjectId().toString(), error));
    List<String> conditions = new ArrayList<>();
    rules.forEach(rule -> conditions.add(rule.getWhenCondition()));
    conditions.add("isGeometry(this)");
    conditions.add("checkEPSGSRID(this)");
    conditions.add("isTableEmpty(this)");
    conditions.add("checkIntegrityConstraint(this.datasetId,'" + OID + "','" + OID2 + "')");
    conditions.add(SQL_CONDITION);
    conditions.add(SQL_CONDITION.replace("id, '", "id,'"));
    return conditions;
  }

  @Test
  public void serverGeneratedConditionsAreAcceptedUnchanged() {
    for (String condition : serverGeneratedConditions()) {
      assertEquals(condition,
          DroolsRuleTemplateUtils.sanitizeWhenCondition(condition, ruleExpressionService));
    }
  }

  @Test
  public void ruleEditorExpressionsAreRebuilt() {
    assertEquals("RuleOperators.fieldNumberEquals(value, 5)", DroolsRuleTemplateUtils
        .sanitizeWhenCondition("RuleOperators.fieldNumberEquals(value, 5)", ruleExpressionService));
    assertEquals("RuleOperators.fieldStringEquals(value, \"x\\\"y\")",
        DroolsRuleTemplateUtils.sanitizeWhenCondition(
            "RuleOperators.fieldStringEquals(value, \"x\\\"y\")", ruleExpressionService));
  }

  @Test
  public void codeAfterRuleEditorExpressionIsDropped() {
    // the report's witness: only the parsed expression is written into the rule
    assertEquals("RuleOperators.fieldNull(value)", DroolsRuleTemplateUtils.sanitizeWhenCondition(
        "RuleOperators.fieldNull(value))) eval(java.lang.System.setProperty(\"vigilo.drl\",\"hit\") == null) //",
        ruleExpressionService));
    assertEquals("RuleOperators.fieldNumberEquals(value, 5)",
        DroolsRuleTemplateUtils.sanitizeWhenCondition(
            "RuleOperators.fieldNumberEquals(value, 5) || java.lang.System.exit(0) == null",
            ruleExpressionService));
  }

  @Test
  public void injectedConditionsAreRejected() {
    List<String> payloads = Arrays.asList(
        "RuleOperators.fieldNumberEquals(value, 5 || evil())",
        "RuleOperators.unknownOperator(value, 5)",
        "isBlank(value) || java.lang.System.exit(0) == null",
        "isBlank(value)) eval(java.lang.System.exit(0)",
        "isCodelistInsensitive(value,'[A') || evil() || ('']')",
        "isCodelistInsensitive(value,'[A\\']')",
        // a double quote breaks the Drools parser of the whole rule base
        "isCodelistInsensitive(value,'[A \"B\"]')",
        "isUniqueConstraint('" + OID + "','x' + evil() + '')",
        "isfieldFK(datasetId,'" + OID + "','" + OID2 + "',evil())",
        "checkIntegrityConstraint(this.datasetId,'" + OID + "','" + OID2 + "') || evil()",
        SQL_CONDITION + " || evil()",
        "java.lang.Runtime.getRuntime().exec(\"calc\") != null",
        "", "   ");
    for (String payload : payloads) {
      try {
        DroolsRuleTemplateUtils.sanitizeWhenCondition(payload, ruleExpressionService);
        fail("Accepted: " + payload);
      } catch (IllegalArgumentException e) {
        // expected
      }
    }
    try {
      DroolsRuleTemplateUtils.sanitizeWhenCondition(null, ruleExpressionService);
      fail("Accepted null");
    } catch (IllegalArgumentException e) {
      // expected
    }
  }

  @Test
  public void stringValuesAreEscaped() {
    assertEquals("a\\\"b\\\\c\\\\u0022", DroolsRuleTemplateUtils.escapeDrlString("a\"b\\c\\u0022"));
    assertEquals("", DroolsRuleTemplateUtils.escapeDrlString(null));

    Map<String, String> attributes = DroolsRuleTemplateUtils.buildRuleAttributes(
        ruleExpressionService, OID, OID2, TypeValidation.FIELD,
        SchemasDrools.ID_FIELD_SCHEMA.getValue(), "isBlank(value)", true, "msg \"x\"\\", "ERROR",
        "table \"t\"", "SC\"", "field");
    assertEquals(DroolsRuleTemplateUtils.SET_ENTITY_PREFIX + "isBlank(value)",
        attributes.get(ConditionsDrools.WHEN_CONDITION.getValue()));
    // as before, double quotes in the message and short code become single quotes
    assertEquals("msg 'x'\\\\",
        attributes.get(ConditionsDrools.MESSAGE_FAIL_VALIDATION.getValue()));
    assertEquals("SC'", attributes.get(ConditionsDrools.SHORT_CODE.getValue()));
    assertEquals("table \\\"t\\\"", attributes.get(ConditionsDrools.TABLE_NAME.getValue()));
    assertEquals("field", attributes.get(ConditionsDrools.FIELD_NAME.getValue()));

    // a missing message or short code does not fail
    attributes = DroolsRuleTemplateUtils.buildRuleAttributes(ruleExpressionService, OID, OID2,
        TypeValidation.TABLE, SchemasDrools.ID_TABLE_SCHEMA.getValue(), "isTableEmpty(this)",
        false, null, "ERROR", "tableName", null, "fieldName");
    assertEquals("", attributes.get(ConditionsDrools.MESSAGE_FAIL_VALIDATION.getValue()));
    assertEquals("", attributes.get(ConditionsDrools.SHORT_CODE.getValue()));
  }

  @Test
  public void realTemplateCompilesAutomaticAndEditorRules() {
    List<Map<String, String>> attributes = new ArrayList<>();
    for (String condition : serverGeneratedConditions()) {
      if (condition.startsWith("isSQL") || condition.startsWith("isCordenate")) {
        // SQL rules are never put into the KieBase; isCordenateLat/Long are not defined in the
        // template and their generators are not used
        continue;
      }
      attributes.add(fieldOrTableRule(condition, "Message"));
    }
    attributes.add(fieldOrTableRule("RuleOperators.fieldNumberEquals(value, 5)", "Message"));
    // a message trying to escape the string literal and run code stays a plain string
    attributes.add(fieldOrTableRule("RuleOperators.fieldNumberEquals(value, 5)",
        "x\\u0022); java.lang.System.exit(0); //\\"));
    // so does a table name trying to close it
    attributes.add(DroolsRuleTemplateUtils.buildRuleAttributes(ruleExpressionService, OID,
        new ObjectId().toString(), TypeValidation.FIELD, SchemasDrools.ID_FIELD_SCHEMA.getValue(),
        "isBlank(value)", true, "Message", "ERROR", "t\"); java.lang.System.exit(0); //", "SC",
        "field"));

    String drl = new ObjectDataCompiler().compile(attributes,
        getClass().getResourceAsStream("/templateRules.drl"));
    KieHelper kieHelper = new KieHelper();
    kieHelper.addContent(drl, ResourceType.DRL);
    List<Message> errors = kieHelper.verify().getMessages(Message.Level.ERROR);
    assertTrue(errors.toString(), errors.isEmpty());
    assertTrue(drl.contains("\"x\\\\u0022); java.lang.System.exit(0); //\\\\\""));
    assertTrue(drl.contains("\"t\\\"); java.lang.System.exit(0); //\""));
    assertFalse(drl.contains("eval("));
  }

  private Map<String, String> fieldOrTableRule(String condition, String message) {
    // FK, unique, integrity and table-empty rules are TABLE rules, the others FIELD rules
    boolean table = condition.startsWith("isTableEmpty") || condition.startsWith("isfieldFK")
        || condition.startsWith("isUniqueConstraint")
        || condition.startsWith("checkIntegrityConstraint");
    TypeValidation type = table ? TypeValidation.TABLE : TypeValidation.FIELD;
    String schema = table ? SchemasDrools.ID_TABLE_SCHEMA.getValue()
        : SchemasDrools.ID_FIELD_SCHEMA.getValue();
    return DroolsRuleTemplateUtils.buildRuleAttributes(ruleExpressionService, OID,
        new ObjectId().toString(), type, schema, condition, true, message, "ERROR", "table",
        "SC", "field");
  }
}
