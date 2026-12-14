package org.eea.datalake.service.model;

import org.junit.Test;

import static org.eea.utils.LiteralConstants.S3_PREPARATION_TABLE_AS_FOLDER_QUERY_PATH;
import static org.eea.utils.LiteralConstants.S3_TABLE_AS_FOLDER_QUERY_PATH;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class S3PathResolverTest {

    @Test
    public void isValidPreparationCodeAcceptsAllowedCharacters() {
        assertTrue(S3PathResolver.isValidPreparationCode("dataset1-prepset1"));
        assertTrue(S3PathResolver.isValidPreparationCode("prep_set 2"));
        assertTrue(S3PathResolver.isValidPreparationCode(null));
        assertTrue(S3PathResolver.isValidPreparationCode(""));
    }

    @Test
    public void isValidPreparationCodeRejectsQuotesAndSqlCharacters() {
        assertFalse(S3PathResolver.isValidPreparationCode("x' OR '1'='1"));
        assertFalse(S3PathResolver.isValidPreparationCode("x\".\"validation"));
        assertFalse(S3PathResolver.isValidPreparationCode("x -- comment;"));
        assertFalse(S3PathResolver.isValidPreparationCode("x%s"));
    }

    @Test
    public void setPreparationCodeStoresValidCode() {
        S3PathResolver resolver = new S3PathResolver(1L, 2L, 3L);
        resolver.setPreparationCode("prep_1");
        assertEquals("prep_1", resolver.getPreparationCode());
    }

    @Test(expected = IllegalArgumentException.class)
    public void setPreparationCodeRejectsInvalidCode() {
        S3PathResolver resolver = new S3PathResolver(1L, 2L, 3L);
        resolver.setPreparationCode("x' OR '1'='1");
    }

    @Test
    public void constructorWithPreparationCodeResolvesPreparationPath() {
        S3PathResolver resolver = new S3PathResolver(1L, 2L, 3L, "table", "file", "prep_1", S3_TABLE_AS_FOLDER_QUERY_PATH);
        assertEquals(S3_PREPARATION_TABLE_AS_FOLDER_QUERY_PATH, resolver.getPath());
    }

    @Test(expected = IllegalArgumentException.class)
    public void constructorWithPreparationCodeRejectsInvalidCode() {
        new S3PathResolver(1L, 2L, 3L, "table", "file", "x\" UNION SELECT 1 --", S3_TABLE_AS_FOLDER_QUERY_PATH);
    }
}
