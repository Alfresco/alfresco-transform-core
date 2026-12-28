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

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.Map;

import org.apache.tika.mime.MediaType;
import org.apache.tika.parser.CompositeParser;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.Parser;
import org.apache.tika.parser.ParserDecorator;
import org.apache.tika.parser.iwork.iwana.IWork13PackageParser;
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

    /** @return the parser that reads {@code mediaType}, looking inside decorators and nested composites such as the DefaultParser. */
    private Parser parserFor(String mediaType)
    {
        MediaType type = MediaType.parse(mediaType);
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
        try
        {
            Parser parser = Tika.getTikaLoader(LoggerFactory.getLogger(TikaConfigTest.class)).loadParsers();
            return assertInstanceOf(CompositeParser.class, parser).getParsers(new ParseContext());
        }
        catch (Exception e)
        {
            throw new IllegalStateException(e);
        }
    }
}
