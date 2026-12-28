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
package org.alfresco.transform.tika.parsers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.InputStream;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.tika.io.TikaInputStream;
import org.apache.tika.metadata.HttpHeaders;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.TIFF;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.sax.BodyContentHandler;
import org.junit.jupiter.api.Test;

import org.alfresco.transform.base.executors.RuntimeExec;

public class ExifToolParserTest
{

    ExifToolParser exifToolParser = new ExifToolParser();

    @Test
    public void testFindSeparator()
    {
        assertEquals("|||", ExifToolParser.findSeparator(List.of("exiftool", "-args", "-G1", "-sep", "|||", "${INPUT_FILE}")));
        assertEquals("Test something bonkers 112!£$%^£$^",
                ExifToolParser.findSeparator(List.of("exiftool", "-sep", "Test something bonkers 112!£$%^£$^")));
        assertEquals(ExifToolParser.DEFAULT_SEPARATOR, ExifToolParser.findSeparator(List.of("exiftool", "-args", "${INPUT_FILE}")));
        // -sep with nothing after it
        assertEquals(ExifToolParser.DEFAULT_SEPARATOR, ExifToolParser.findSeparator(List.of("exiftool", "-sep")));
    }

    @Test
    public void testASeparatorAtTheEndOfThePropertyCommandIsFound()
    {
        RuntimeExec exec = mock(RuntimeExec.class);
        when(exec.getCommand()).thenReturn(new String[]{"exiftool", "-args", "-G1", "${INPUT}", "-sep", "\"|||\""});

        assertEquals("|||", new ExifToolParser(exec, Set.of()).getSeparator());
    }

    @Test
    public void testEnvIsKeptWhenItStillSetsAVariable()
    {
        List<String> commandLine = ExifToolParser.toTikaCommandLine(
                "env", "LANG=C", "FOO=${OUTPUT}", "exiftool", "-args", "${INPUT}");

        assertEquals(List.of("env", "LANG=C", "exiftool", "-args", "${INPUT_FILE}"), commandLine);
    }

    @Test
    public void testTheSeparatorIsTakenFromTheJsonConfig()
    {
        assertEquals("|||", exifToolParser.getSeparator());
    }

    @Test
    public void testThePropertyCommandIsConvertedToTheExternalParserCommandLine()
    {
        // The arguments of the transform.core.tika.exifTool.unixOS property, as RuntimeExec splits them
        List<String> commandLine = ExifToolParser.toTikaCommandLine(
                "env", "FOO=${OUTPUT}", "exiftool", "-args", "-G1", "-sep", "\"|||\"", "${INPUT}");

        assertEquals(List.of("exiftool", "-args", "-G1", "-sep", "|||", "${INPUT_FILE}"), commandLine);
    }

    @Test
    public void testACommandWithoutTheOutputPrefixKeepsItsArguments()
    {
        List<String> commandLine = ExifToolParser.toTikaCommandLine("exiftool", "-args", "-G1", "${INPUT}");

        assertEquals(List.of("exiftool", "-args", "-G1", "${INPUT_FILE}"), commandLine);
    }

    @Test
    public void testTheCapturePatternTakesTheValueOfItsOwnTagOnly()
    {
        Pattern creator = Pattern.compile(ExifToolParser.capturePattern("XMP-dc:Creator"));

        Matcher match = creator.matcher("-XMP-dc:Creator=John Smith|||Jane Doe");
        assertTrue(match.find());
        assertEquals("John Smith|||Jane Doe", match.group(1));

        assertFalse(creator.matcher("-XMP-dc:CreatorTool=Camera").find());
        assertFalse(creator.matcher("-IFD0:Make=Canon").find());
    }

    /**
     * Without ExifTool, the parser must report no types, so the error is logged, and an image must still get the metadata of Tika's own image parsers. An {@code _mime-include} in {@code exiftool-config.json} would report the types without the install check and then fail to run ExifTool.
     */
    @Test
    public void testWithoutExifToolAnImageIsLeftToTikasOwnParsers() throws Exception
    {
        ExifToolParser parser = new ExifToolParser(null, Set.of("XMP-dc:Creator"),
                externalParser -> externalParser.putArray("checkCommandLine").add("no-such-exiftool-command").add("-ver"));

        assertTrue(parser.getSupportedTypes(new ParseContext()).isEmpty(),
                "The image types are reported although ExifTool is not available");

        Metadata metadata = new Metadata();
        metadata.set(HttpHeaders.CONTENT_TYPE, "image/jpeg");
        try (InputStream image = getClass().getClassLoader().getResourceAsStream("quickIPTC-EXT.jpg");
                TikaInputStream stream = TikaInputStream.get(image))
        {
            parser.parse(stream, new BodyContentHandler(-1), metadata, new ParseContext());
        }
        assertNotNull(metadata.get(TIFF.IMAGE_WIDTH), "Tika's own JPEG parser did not run");
    }

    @Test
    public void testTheCapturePatternTreatsTheTagLiterally()
    {
        // The tag is quoted, so its dots and brackets are not read as regex syntax
        Pattern tag = Pattern.compile(ExifToolParser.capturePattern("XMP-x.y:Tag(1)"));

        assertTrue(tag.matcher("-XMP-x.y:Tag(1)=value").find());
        assertFalse(tag.matcher("-XMP-xzy:Tag1=value").find());
    }
}
