package org.telegram.tghub;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyPermanentlyInvalidatedException;
import android.security.keystore.KeyProperties;

import java.security.KeyStore;
import java.security.KeyStoreException;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * The secrets of TGHub Sync lie in the account's database, wrapped with a key that never leaves the Android Keystore
 * (AES-256-GCM, one key per user). A copy of the database is of no use on another phone.
 */
final class TGHubSyncSecrets {

    private static final String STORE = "AndroidKeyStore";
    private static final String CIPHER = "AES/GCM/NoPadding";
    private static final int IV = 12, TAG = 128;

    private final String alias;

    TGHubSyncSecrets(long userId) {
        alias = "tghub_sync_" + userId;
    }

    private SecretKey key(boolean make) throws Exception {
        final KeyStore store = KeyStore.getInstance(STORE);
        store.load(null);
        SecretKey key = (SecretKey) store.getKey(alias, null);
        if (key == null) {
            // Some versions say so too when the Keystore fails: it has to show that it works before that is believed,
            // for a key that is missing ends the connection, and a new one would replace it
            final String probe = alias + "_probe";
            generate(probe);
            if (store.getKey(probe, null) == null) {
                throw new KeyStoreException();
            }
            store.deleteEntry(probe);
            key = (SecretKey) store.getKey(alias, null);
        }
        return key != null || !make ? key : generate(alias);
    }

    private static SecretKey generate(String alias) throws Exception {
        final KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE);
        generator.init(new KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build());
        return generator.generateKey();
    }

    /** The Keystore chooses the initialisation vector itself; the name of the row is bound to its secret. */
    synchronized byte[] wrap(byte[] name, byte[] secret) throws Exception {
        final Cipher cipher = Cipher.getInstance(CIPHER);
        cipher.init(Cipher.ENCRYPT_MODE, key(true));
        cipher.updateAAD(name);
        final byte[] sealed = cipher.doFinal(secret), iv = cipher.getIV();
        if (iv.length != IV) {
            throw new IllegalStateException();
        }
        final byte[] result = new byte[IV + sealed.length];
        System.arraycopy(iv, 0, result, 0, IV);
        System.arraycopy(sealed, 0, result, IV, sealed.length);
        return result;
    }

    /** Null: the key is gone, or it is another one, for good. Throws if the Keystore does not answer now. */
    synchronized byte[] unwrap(byte[] name, byte[] wrapped) throws Exception {
        final SecretKey key = key(false);
        if (key == null || wrapped.length < IV + TAG / 8) {
            return null;
        }
        try {
            final Cipher cipher = Cipher.getInstance(CIPHER);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG, wrapped, 0, IV));
            cipher.updateAAD(name);
            return cipher.doFinal(wrapped, IV, wrapped.length - IV);
        } catch (AEADBadTagException | KeyPermanentlyInvalidatedException e) {
            return null;
        }
    }

    synchronized void delete() {
        try {
            final KeyStore store = KeyStore.getInstance(STORE);
            store.load(null);
            store.deleteEntry(alias);
        } catch (Exception ignored) {
            // what it had wrapped is deleted all the same
        }
    }
}
