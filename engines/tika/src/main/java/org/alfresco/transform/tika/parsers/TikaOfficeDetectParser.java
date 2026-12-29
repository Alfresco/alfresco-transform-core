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

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

import org.apache.poi.poifs.filesystem.FileMagic;
import org.apache.poi.util.IOUtils;
import org.apache.tika.exception.TikaException;
import org.apache.tika.io.TikaInputStream;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.mime.MediaType;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.Parser;
import org.apache.tika.parser.microsoft.OfficeParser;
import org.apache.tika.parser.microsoft.ooxml.OOXMLParser;
import org.xml.sax.ContentHandler;
import org.xml.sax.SAXException;

///////// THIS FILE WAS A COPY OF THE CODE IN alfresco-repository /////////////

/**
 * <a href="http://tika.apache.org/Apache Tika">Apache Tika</a> assumes that you either know exactly what your content is, or that you'll leave it to auto-detection. Within Alfresco, we usually do know. However, from time to time, we don't know if we have one of the old or one of the new office files (eg .xls and .xlsx). This class allows automatically selects the appropriate old (OLE2) or new (OOXML) Tika parser as required.
 *
 * @author Nick Burch
 */
public class TikaOfficeDetectParser implements Parser
{
    private final Parser ole2Parser = new OfficeParser();
    private final Parser ooxmlParser = new OOXMLParser();

    public Set<MediaType> getSupportedTypes(ParseContext parseContext)
    {
        Set<MediaType> types = new HashSet<>();
        types.addAll(ole2Parser.getSupportedTypes(parseContext));
        types.addAll(ooxmlParser.getSupportedTypes(parseContext));
        return types;
    }

    public void parse(TikaInputStream stream,
            ContentHandler handler, Metadata metadata,
            ParseContext parseContext) throws IOException, SAXException,
            TikaException
    {
        // A TikaInputStream supports mark, so the start can be read and then the whole stream passed on. The caller closes it.
        byte[] initial4 = new byte[4];
        stream.mark(initial4.length);
        IOUtils.readFully(stream, initial4);
        stream.reset();

        Parser parser = FileMagic.valueOf(initial4) == FileMagic.OOXML ? ooxmlParser : ole2Parser;
        parser.parse(stream, handler, metadata, parseContext);
    }
}
