/*
 * #%L
 * Alfresco Transform Core
 * %%
 * Copyright (C) 2005 - 2025 Alfresco Software Limited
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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR;
import static org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY;

import static org.alfresco.transform.common.Mimetype.MIMETYPE_TEXT_PLAIN;
import static org.alfresco.transform.tika.OoxmlTestDocuments.withMalformedXml;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;

import org.apache.tika.io.TikaInputStream;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.Zip;
import org.apache.tika.parser.AutoDetectParser;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.sax.BodyContentHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import org.alfresco.transform.base.transform.EngineStatus;

/**
 * Feeds damaged documents to the real Tika, POI and PDFBox and asserts the engine's status, so library changes to exceptions or wording fail here.
 */
// The Tika entry point declares Exception.
@SuppressWarnings("PMD.SignatureDeclareThrowsException")
class TikaFailureClassificationTest
{
    static Stream<Arguments> damagedDocuments()
    {
        return Stream.of(
                // the part Tika needs is missing
                Arguments.of("quick.pptx", Damage.MOSTLY_REMOVED),
                // OLE2: POI throws IndexOutOfBoundsException, which only the throw site can classify
                Arguments.of("quick.doc", Damage.HALVED),
                Arguments.of("quick.doc", Damage.MOSTLY_REMOVED),
                Arguments.of("quick.doc", Damage.BODY_SCRAMBLED),
                // ODF
                Arguments.of("quick.odt", Damage.HALVED),
                Arguments.of("quick.odt", Damage.BODY_SCRAMBLED),
                // PDF: PDFBox cannot find the trailer
                Arguments.of("quick.pdf", Damage.HALVED),
                Arguments.of("quick.pdf", Damage.MOSTLY_REMOVED),
                Arguments.of("quick.pdf", Damage.BODY_SCRAMBLED));
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("damagedDocuments")
    void testADamagedDocumentIsTerminal(String name, Damage damage) throws Exception
    {
        byte[] damaged = damage.apply(read(name));

        Exception e = assertThrows(Exception.class, () -> parse(damaged),
                name + " " + damage + " must fail");

        assertEquals(UNPROCESSABLE_ENTITY, EngineStatus.of(e),
                () -> name + " " + damage + " was reported as " + EngineStatus.of(e) + ": " + describe(e));
    }

    /**
     * Tika 4 repairs ("salvages") these zip based documents and flags them. Tika 3 failed all but the halved ones, which it read partly without a flag.
     */
    static Stream<Arguments> salvagedDocuments()
    {
        return Stream.of(
                // central directory gone, most entries left
                Arguments.of("quick.docx", Damage.HALVED),
                Arguments.of("quick.xlsx", Damage.HALVED),
                Arguments.of("quick.pptx", Damage.HALVED),
                // zip structure gone
                Arguments.of("quick.docx", Damage.MOSTLY_REMOVED),
                Arguments.of("quick.xlsx", Damage.MOSTLY_REMOVED),
                // zip entries present but deflate streams undecodable
                Arguments.of("quick.docx", Damage.BODY_SCRAMBLED),
                Arguments.of("quick.xlsx", Damage.BODY_SCRAMBLED),
                Arguments.of("quick.pptx", Damage.BODY_SCRAMBLED));
    }

    /**
     * The direction agreed in the review of PR 1412: a document Tika can salvage is a successful transform, which may return partial or no text.
     */
    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("salvagedDocuments")
    void testADamagedZipDocumentThatTikaSalvagesTransforms(String name, Damage damage) throws Exception
    {
        byte[] damaged = damage.apply(read(name));

        assertDoesNotThrow(() -> parse(damaged), name + " " + damage + " must be salvaged, not failed");

        // Proves the success comes from the repair, so a test document that stops being damaged is noticed
        Metadata metadata = new Metadata();
        try (TikaInputStream stream = TikaInputStream.get(damaged))
        {
            new AutoDetectParser().parse(stream, new BodyContentHandler(-1), metadata, new ParseContext());
        }
        assertEquals(Boolean.TRUE, metadata.getBoolean(Zip.SALVAGED),
                () -> name + " " + damage + " was read without Tika flagging it as salvaged");
    }

    @ParameterizedTest(name = "{0} with malformed {1}")
    @MethodSource("org.alfresco.transform.tika.OoxmlTestDocuments#malformedXmlParts")
    void testMalformedOoxmlXmlIsTerminal(String name, String part) throws Exception
    {
        byte[] damaged = withMalformedXml(read(name), part);
        Exception e = assertThrows(Exception.class, () -> parse(damaged),
                name + " with malformed " + part + " must fail");

        assertEquals(UNPROCESSABLE_ENTITY, EngineStatus.of(e), describe(e));
    }

    @Test
    void testAnEmptyDocumentIsTerminal()
    {
        Exception e = assertThrows(Exception.class, () -> parse(new byte[0]));

        assertEquals(UNPROCESSABLE_ENTITY, EngineStatus.of(e), describe(e));
    }

    @Test
    void testXmlThatIsNotWellFormedIsTerminal()
    {
        Exception e = assertThrows(Exception.class,
                () -> parse("<?xml version=\"1.0\"?><a><b></a>".getBytes(StandardCharsets.UTF_8)));

        assertEquals(UNPROCESSABLE_ENTITY, EngineStatus.of(e), describe(e));
    }

    /** A source that fails to read mid-parse must stay retryable. */
    @Test
    void testAReadThatFailsUnderTheParserIsRetryable() throws IOException
    {
        byte[] start = read("quick.docx");
        // Serves the first half of the document, then fails as a dropped source would.
        try (InputStream failingRead = new InputStream() {
            private int position;

            @Override
            public int read() throws IOException
            {
                if (position >= start.length / 2)
                {
                    throw new IOException("Unexpected read failure");
                }
                return start[position++] & 0xFF;
            }
        })
        {
            Exception e = assertThrows(Exception.class, () -> new Tika().transform(new AutoDetectParser(), null,
                    failingRead, OutputStream.nullOutputStream(),
                    new String[]{Tika.TARGET_MIMETYPE + MIMETYPE_TEXT_PLAIN, Tika.TARGET_ENCODING + "UTF-8"}));

            assertEquals(INTERNAL_SERVER_ERROR, EngineStatus.of(e), describe(e));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"quick.docx", "quick.xlsx", "quick.pptx"})
    void testAnUndamagedDocumentStillTransforms(String name) throws Exception
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        parse(read(name), out);

        assertTrue(out.toString(StandardCharsets.UTF_8).contains("quick brown fox"),
                "Expected the text of the document, but got: " + out.toString(StandardCharsets.UTF_8));
    }

    enum Damage
    {
        /** The file stops half way, like a cut-short download. */
        HALVED
        {
            @Override
            byte[] apply(byte[] original)
            {
                return truncate(original, original.length / 2);
            }
        },
        /** Only the opening fragment survives. */
        MOSTLY_REMOVED
        {
            @Override
            byte[] apply(byte[] original)
            {
                return truncate(original, original.length / 20);
            }
        },
        /** Header intact, so a parser is chosen, but the body is nonsense. */
        BODY_SCRAMBLED
        {
            @Override
            byte[] apply(byte[] original)
            {
                byte[] damaged = original.clone();
                for (int i = 600; i < damaged.length; i += 3)
                {
                    damaged[i] = (byte) 0xA5;
                }
                return damaged;
            }
        };

        abstract byte[] apply(byte[] original);

        static byte[] truncate(byte[] original, int length)
        {
            byte[] shorter = new byte[length];
            System.arraycopy(original, 0, shorter, 0, length);
            return shorter;
        }
    }

    private static void parse(byte[] bytes) throws Exception
    {
        parse(bytes, OutputStream.nullOutputStream());
    }

    private static void parse(byte[] bytes, OutputStream out) throws Exception
    {
        Tika tika = new Tika();
        try (InputStream in = new ByteArrayInputStream(bytes))
        {
            tika.transform(new AutoDetectParser(), null, in, out,
                    new String[]{Tika.TARGET_MIMETYPE + MIMETYPE_TEXT_PLAIN, Tika.TARGET_ENCODING + "UTF-8"});
        }
    }

    private static byte[] read(String name) throws IOException
    {
        try (InputStream in = TikaFailureClassificationTest.class.getClassLoader().getResourceAsStream(name))
        {
            if (in == null)
            {
                throw new IOException("Test resource " + name + " is missing");
            }
            return in.readAllBytes();
        }
    }

    /** @return every exception in the chain, so a failure shows the library's wording. */
    private static String describe(Throwable e)
    {
        StringBuilder sb = new StringBuilder();
        Set<Throwable> seen = new HashSet<>();
        for (Throwable cause = e; cause != null && seen.add(cause); cause = cause.getCause())
        {
            sb.append("\n  caused by ").append(cause.getClass().getName()).append(": ").append(cause.getMessage());
        }
        return sb.toString();
    }
}
