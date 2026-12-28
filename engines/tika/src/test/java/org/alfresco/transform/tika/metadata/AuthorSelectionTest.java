/*
 * #%L
 * Alfresco Transform Core
 * %%
 * Copyright (C) 2005 - 2026 Alfresco Software Limited
 * %%
 * This file is part of the Alfresco software.
 * -
 * If the software was purchased under a paid Alfresco license, the terms of
 * the paid license agreement will prevail.  Otherwise, the software is
 * provided under the following open source license terms:
 * -
 * Alfresco is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * -
 * Alfresco is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 * -
 * You should have received a copy of the GNU Lesser General Public License
 * along with Alfresco. If not, see <http://www.gnu.org/licenses/>.
 * #L%
 */
package org.alfresco.transform.tika.metadata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.TikaCoreProperties;
import org.apache.tika.metadata.XMPDC;
import org.junit.jupiter.api.Test;

import org.alfresco.transform.tika.metadata.extractors.TikaAutoMetadataExtractor;

/**
 * Tika 4 leaves only the first XMP creator in {@code dc:creator} and the full list in {@code xmp:dc:creator}. These tests check that {@code cm:author} still lists every creator, as it did with Tika 3.
 */
class AuthorSelectionTest
{
    private final AbstractTikaMetadataExtractorEmbeddor extractor = new TikaAutoMetadataExtractor();

    @Test
    void testASingleCreatorIsTheAuthor()
    {
        Metadata metadata = new Metadata();
        metadata.add(TikaCoreProperties.CREATOR, "John Smith");

        assertEquals("John Smith", extractor.getAuthor(metadata));
    }

    @Test
    void testEveryXmpCreatorIsTheAuthorWhenThereAreSeveral()
    {
        Metadata metadata = new Metadata();
        metadata.add(TikaCoreProperties.CREATOR, "John Smith");
        metadata.add(XMPDC.CREATOR, "John Smith");
        metadata.add(XMPDC.CREATOR, "Jane Doe");

        assertEquals("John Smith, Jane Doe", extractor.getAuthor(metadata));
    }

    @Test
    void testASingleXmpCreatorDoesNotReplaceTheCreator()
    {
        Metadata metadata = new Metadata();
        metadata.add(TikaCoreProperties.CREATOR, "John Smith");
        metadata.add(XMPDC.CREATOR, "Someone Else");

        assertEquals("John Smith", extractor.getAuthor(metadata));
    }

    @Test
    void testARepeatedXmpCreatorIsListedOnce()
    {
        Metadata metadata = new Metadata();
        metadata.add(XMPDC.CREATOR, "John Smith");
        metadata.add(XMPDC.CREATOR, "Jane Doe");
        metadata.add(XMPDC.CREATOR, " John Smith ");

        assertEquals("John Smith, Jane Doe", extractor.getAuthor(metadata));
    }

    @Test
    void testSeveralCreatorsWithoutXmpAreAllTheAuthor()
    {
        Metadata metadata = new Metadata();
        metadata.add(TikaCoreProperties.CREATOR, "John Smith");
        metadata.add(TikaCoreProperties.CREATOR, "Jane Doe");

        assertEquals("John Smith, Jane Doe", extractor.getAuthor(metadata));
    }

    @Test
    void testThereIsNoAuthorWithoutACreator()
    {
        assertNull(extractor.getAuthor(new Metadata()));
    }
}
