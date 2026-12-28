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
package org.alfresco.transform.tika.transformers;

import static java.nio.charset.StandardCharsets.UTF_8;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.util.Map;

import org.apache.tika.config.loader.TikaJsonConfig;
import org.apache.tika.config.loader.TikaLoader;
import org.apache.tika.mime.MediaType;
import org.apache.tika.parser.CompositeParser;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.Parser;
import org.apache.tika.parser.ParserDecorator;
import org.apache.tika.parser.iwork.iwana.IWork13PackageParser;
import org.apache.tika.parser.microsoft.OfficeParser;
import org.apache.tika.parser.pdf.PDFParser;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/**
 * Checks that {@code tika-config.json} sets up the parsers that {@code tika-config.xml} did before Tika 4.
 */
class TikaConfigTest
{
    private final Map<MediaType, Parser> parsers = parsersByType();

    /**
     * Keynote 13 files are read by the IWork13PackageParser, as they were with Tika 3.x and {@code tika-config.xml}. The ATS-816 PackageParser entry is listed first, so the DefaultParser after it takes the type over.
     */
    @Test
    void testKeynote13IsReadAsItWasOnTika3()
    {
        assertInstanceOf(IWork13PackageParser.class, parserFor("application/vnd.apple.keynote.13"));
    }

    /** The default parser must still be there, or only the PackageParser would be configured. */
    @Test
    void testTheDefaultParsersAreStillConfigured()
    {
        assertInstanceOf(PDFParser.class, parserFor("application/pdf"));
    }

    /** Messages inside an archive are read by this OfficeParser, so it must write their selected headers, such as the Recipients, into the text. */
    @Test
    void testTheOfficeParserWritesMessageHeaders()
    {
        OfficeParser officeParser = assertInstanceOf(OfficeParser.class, parserFor("application/vnd.ms-outlook"));

        assertTrue(officeParser.getDefaultConfig().isWriteSelectHeadersInBody());
    }

    /** Configuring the OfficeParser on its own must not change which parser reads any type. */
    @Test
    void testTheOfficeParserEntryChangesNoParserChoice() throws Exception
    {
        Map<MediaType, Parser> withoutOfficeEntry = parsersByType(TikaLoader.load(TikaJsonConfig.load(new ByteArrayInputStream(
                "{\"parsers\":[{\"package-parser\":{\"_mime-include\":[\"application/vnd.apple.keynote.13\"]}},{\"default-parser\":{}}]}"
                        .getBytes(UTF_8))),
                getClass().getClassLoader()));

        assertEquals(withoutOfficeEntry.keySet(), parsers.keySet());
        for (MediaType type : parsers.keySet())
        {
            assertEquals(parserFor(withoutOfficeEntry, type).getClass(), parserFor(parsers, type).getClass(),
                    () -> "A different parser reads " + type);
        }
    }

    private Parser parserFor(String mediaType)
    {
        return parserFor(parsers, MediaType.parse(mediaType));
    }

    /** @return the parser that reads {@code type}, looking inside decorators and nested composites such as the DefaultParser. */
    private static Parser parserFor(Map<MediaType, Parser> parsers, MediaType type)
    {
        String mediaType = type.toString();
        Parser parser = parsers.get(type);
        assertNotNull(parser, "No parser is configured for " + mediaType);
        while (true)
        {
            if (parser instanceof ParserDecorator decorator)
            {
                parser = decorator.getWrappedParser();
            }
            else if (parser instanceof CompositeParser composite)
            {
                parser = composite.getParsers(new ParseContext()).get(type);
                assertNotNull(parser, "No parser is configured for " + mediaType);
            }
            else
            {
                return parser;
            }
        }
    }

    private static Map<MediaType, Parser> parsersByType()
    {
        return parsersByType(Tika.getTikaLoader(LoggerFactory.getLogger(TikaConfigTest.class)));
    }

    private static Map<MediaType, Parser> parsersByType(TikaLoader loader)
    {
        try
        {
            return assertInstanceOf(CompositeParser.class, loader.loadParsers()).getParsers(new ParseContext());
        }
        catch (Exception e)
        {
            throw new IllegalStateException(e);
        }
    }
}
