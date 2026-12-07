import { Droplet } from 'lucide-react';
import './donation-certificate.css';

type CertificateProps = {
  name: string | null;
  hospital: string | null;
  donationDate: string;
  issuanceDate: string;
  id: string;
};

export function DonationCertificate({name, hospital, donationDate, issuanceDate, id}: CertificateProps) {
  return <div className="donation-certificate">
    <article className="certificate-paper" aria-label="Donation certificate">
      <div className="certificate-frame" aria-hidden="true">
        {['top-left', 'top-right', 'bottom-left', 'bottom-right'].map(corner =>
          <span key={corner} className={'certificate-corner ' + corner} />)}
      </div>
      <Droplet className="certificate-watermark" aria-hidden="true" fill="currentColor" strokeWidth={0} />
      <header className="certificate-header">
        <div className="certificate-brand"><Droplet aria-hidden="true" fill="currentColor" />RaktSetu AI</div>
        <h2>Certificate of Appreciation</h2>
        <div className="certificate-rule" aria-hidden="true" />
      </header>
      <div className="certificate-recipient">
        <p>Presented to</p>
        <div className="certificate-name" data-long={Array.from(name ?? '').length > 100 || undefined}>{name}</div>
        <p className="certificate-message">In appreciation of your completed voluntary blood donation and your contribution to the community.</p>
      </div>
      <div className="certificate-seal">
        <Droplet aria-hidden="true" fill="currentColor" />
        <span>Voluntary<br />blood donor</span>
      </div>
      <footer className="certificate-footer">
        <dl>
          <div><dt>Issuing hospital</dt><dd>{hospital}</dd></div>
          <div><dt>Donation date</dt><dd>{donationDate}</dd></div>
          <div><dt>Issuance date</dt><dd>{issuanceDate}</dd></div>
        </dl>
        <p className="certificate-id"><span>Certificate ID</span> {id}</p>
        <p className="certificate-disclaimer">For recognition only. This certificate does not certify medical fitness and is not a government document.</p>
      </footer>
    </article>
  </div>;
}