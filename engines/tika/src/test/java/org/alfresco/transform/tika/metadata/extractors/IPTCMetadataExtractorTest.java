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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import static org.alfresco.transform.common.Mimetype.MIMETYPE_IMAGE_JPEG;
import static org.alfresco.transform.common.Mimetype.MIMETYPE_METADATA_EXTRACT;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.tika.parser.ParseContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import org.alfresco.transform.base.executors.RuntimeExec;
import org.alfresco.transform.tika.parsers.ExifToolParser;
import org.alfresco.transform.tika.parsers.StandInExifTool;

public class IPTCMetadataExtractorTest
{
    IPTCMetadataExtractor extractor = new IPTCMetadataExtractor((RuntimeExec) null);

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

    /**
     * Two requests on one extractor, each mapping an ExifTool tag that the default mapping does not have. Each must get the value of its own tag and not the other's, which fails if a request's tags are not captured or another request's parser is used.
     */
    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "The stand-in for ExifTool is a shell script")
    public void testEachRequestGetsTheValueOfItsOwnTag(@TempDir Path dir) throws Exception
    {
        Path script = dir.resolve("exiftool.sh");
        Files.writeString(script, "printf '%s\\n' '-XMP-dc:Publisher=Quick Publishing' '-XMP-xmp:Rating=4'\n");
        IPTCMetadataExtractor standIn = new IPTCMetadataExtractor(tags -> StandInExifTool.parser(script, tags));

        assertEquals(Map.of("cm:publisher", "Quick Publishing"),
                extract(standIn, "{\"XMP-dc:Publisher\": [\"cm:publisher\"]}"));
        assertEquals(Map.of("cm:rating", "4"),
                extract(standIn, "{\"XMP-xmp:Rating\": [\"cm:rating\"]}"));
    }

    @Test
    public void testEachRequestExtractsItsOwnRealExifToolTag() throws Exception
    {
        assumeTrue(!extractor.getParser(Set.of()).getSupportedTypes(new ParseContext()).isEmpty(),
                "ExifTool must be installed for real tag extraction");

        assertEquals(Map.of("exif:pixelXDimension", "409"),
                extract(extractor, "{\"File:ImageWidth\": [\"exif:pixelXDimension\"]}"));
        assertEquals(Map.of("exif:pixelYDimension", "92"),
                extract(extractor, "{\"File:ImageHeight\": [\"exif:pixelYDimension\"]}"));
    }

    private static Map<String, Object> extract(IPTCMetadataExtractor extractor, String extractMapping) throws Exception
    {
        ByteArrayOutputStream metadata = new ByteArrayOutputStream();
        try (InputStream image = IPTCMetadataExtractorTest.class.getClassLoader().getResourceAsStream("quickIPTC-EXT.jpg"))
        {
            extractor.transform(MIMETYPE_IMAGE_JPEG, image, MIMETYPE_METADATA_EXTRACT, metadata,
                    Map.of("extractMapping", extractMapping), null);
        }
        return new ObjectMapper().readValue(metadata.toByteArray(), new TypeReference<>() {});
    }
}
