/*
 * #%L
 * Alfresco Transform Core
 * %%
 * Copyright (C) 2005 - 2022 Alfresco Software Limited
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
package org.alfresco.transform.tika.metadata.extractors;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;

import org.junit.jupiter.api.Test;

import org.alfresco.transform.tika.parsers.ExifToolParser;

public class IPTCMetadataExtractorTest
{
    IPTCMetadataExtractor extractor = new IPTCMetadataExtractor(null);

    @Test
    public void testIptcToIso8601DateStrings()
    {
        String[] testStrings = {"1890:01:01", "1901:02:01 00:00:00.000Z", "1901-02-01 00:00:00.000Z",
                "1901-02-01T00:00:00.000Z", "1901:02:01T00:00+00:00", "1901:02:01 00:00+00:00"};
        String[] expected = {"1890-01-01", "1901-02-01T00:00:00.000Z", "1901-02-01T00:00:00.000Z",
                "1901-02-01T00:00:00.000Z", "1901-02-01T00:00+00:00", "1901-02-01T00:00+00:00"};

        assertArrayEquals(expected, extractor.iptcToIso8601DateStrings(testStrings));
    }

    @Test
    public void testARequestWithinTheDefaultMappingSharesTheDefaultParser()
    {
        ExifToolParser defaultParser = extractor.getParser(Set.of());

        assertSame(defaultParser, extractor.getParser(Set.of("XMP-dc:Creator")));
        assertSame(defaultParser, extractor.getParser(Set.of()));
    }

    @Test
    public void testARequestWithItsOwnTagsGetsItsOwnParserOnce()
    {
        Set<String> requestKeys = Set.of("XMP-dc:Creator", "XMP-custom:NotInTheDefaultMapping");

        ExifToolParser requestParser = extractor.getParser(requestKeys);

        assertNotSame(extractor.getParser(Set.of()), requestParser);
        assertSame(requestParser, extractor.getParser(Set.of("XMP-custom:NotInTheDefaultMapping", "XMP-dc:Creator")));
    }

    @Test
    public void testWithoutARequestTheDefaultParserIsUsed()
    {
        // No request has set a mapping, as when extractMetadata is called directly
        assertSame(extractor.getParser(Set.of()), extractor.getParser());
    }

    @Test
    public void testOnlyAFewRequestParsersAreKept()
    {
        ExifToolParser defaultParser = extractor.getParser(Set.of());

        for (int i = 0; i <= IPTCMetadataExtractor.MAX_REQUEST_PARSERS * 2; i++)
        {
            extractor.getParser(Set.of("XMP-custom:Tag" + i));
        }

        assertTrue(extractor.requestParserCount() <= IPTCMetadataExtractor.MAX_REQUEST_PARSERS,
                () -> extractor.requestParserCount() + " request parsers are kept");
        assertSame(defaultParser, extractor.getParser(Set.of()), "The default parser was dropped");
    }
}
