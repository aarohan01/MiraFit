import com.android.apksig.ApkSigner;
import com.android.apksig.ApkVerifier;
import java.io.Console;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;

class SignMiraFit {
    public static void main(String[] args) throws Exception {
        Path dir=Path.of(System.getProperty("user.home"),".mirafit");
        Path store=dir.resolve("MiraFit.p12"), pin=dir.resolve("certificate.txt");
        Path input=Path.of("MiraFit-unsigned.apk"), out=Path.of("MiraFit-personal.apk");
        if(!Files.isRegularFile(input)) throw new IllegalStateException("Extract the complete zip before signing.");
        Files.createDirectories(dir);
        Console console=System.console();
        if(console==null) throw new IllegalStateException("Run interactively from a terminal.");
        if(!Files.exists(store)){
            if(Files.exists(pin)) throw new IllegalStateException("Restore your original MiraFit.p12 before continuing.");
            System.out.println("First setup only. If you previously signed MiraFit, restore "+store+" instead.");
            if(!"CREATE".equals(console.readLine("Type CREATE to make a new signing identity: ")))return;
            String exe=System.getProperty("os.name").startsWith("Windows")?"keytool.exe":"keytool";
            String tool=Path.of(System.getProperty("java.home"),"bin",exe).toString();
            System.out.println("Choose a unique long password and save it in your password manager.");
            int exit=new ProcessBuilder(tool,"-genkeypair","-alias","mirafit","-keyalg","RSA","-keysize","3072","-sigalg","SHA256withRSA","-validity","20000","-storetype","PKCS12","-keystore",store.toString(),"-dname","CN=MiraFit Personal").inheritIO().start().waitFor();
            if(exit!=0) throw new IllegalStateException("Key creation failed.");
        }
        char[] password=console.readPassword("Enter signing password to sign this update: ");
        if(password==null)return;
        try{
            KeyStore keys=KeyStore.getInstance("PKCS12");
            try(var stream=Files.newInputStream(store)){keys.load(stream,password);}
            var cert=(X509Certificate)keys.getCertificate("mirafit");
            var key=(PrivateKey)keys.getKey("mirafit",password);
            String fingerprint=hash("SHA-256",cert);
            String pinned=Files.exists(pin)?Files.readString(pin).lines().findFirst().orElse("").strip():fingerprint;
            if(pinned.isEmpty()) throw new IllegalStateException(pin+" is empty. Restore it from your backup before continuing.");
            if(!pinned.equals(fingerprint))
                throw new IllegalStateException("Signing key has changed. Restore the original before continuing.");
            var config=new ApkSigner.SignerConfig.Builder("mirafit",key,List.of(cert)).build();
            Path temp=Files.createTempFile(Path.of("."),"verification-",".apk");
            try {
                new ApkSigner.Builder(List.of(config)).setInputApk(input.toFile()).setOutputApk(temp.toFile())
                    .setV4SigningEnabled(false).build().sign();
                var result=new ApkVerifier.Builder(temp.toFile()).build().verify();
                if(!result.isVerified()||!result.getSignerCertificates().equals(List.of(cert)))throw new SecurityException("APK verification failed.");
                if(!Files.exists(pin))Files.writeString(pin,fingerprint+"\nOAuth SHA-1 "+hash("SHA-1",cert)+"\n",StandardOpenOption.CREATE_NEW);
                Files.move(temp,out,StandardCopyOption.REPLACE_EXISTING);
            } finally {Files.deleteIfExists(temp);}
            System.out.println("Verified "+out.toAbsolutePath()+"\nBack up "+dir+" privately. Keep the password separately.\nSHA-256 "+fingerprint+"\nOAuth SHA-1 "+hash("SHA-1",cert));
        }finally{Arrays.fill(password,'\0');}
    }
    static String hash(String algorithm,X509Certificate cert)throws Exception{
        return HexFormat.ofDelimiter(":").withUpperCase().formatHex(MessageDigest.getInstance(algorithm).digest(cert.getEncoded()));
    }
}
